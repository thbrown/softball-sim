package com.github.thbrown.softballsim.optimizer.impl.markovchain;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.commons.math3.util.Pair;
import com.github.thbrown.softballsim.Result;
import com.github.thbrown.softballsim.ResultStatusEnum;
import com.github.thbrown.softballsim.data.gson.DataStats;
import com.github.thbrown.softballsim.datasource.ProgressTracker;
import com.github.thbrown.softballsim.lineup.BattingLineup;
import com.github.thbrown.softballsim.lineupindexer.BattingLineupIndexer;
import com.github.thbrown.softballsim.lineupindexer.LineupTypeEnum;
import com.github.thbrown.softballsim.optimizer.Optimizer;
import com.github.thbrown.softballsim.util.HistogramUtils;

/**
 * Scores lineups exactly using {@link ExpectedRunsCalculator}. If there are few enough possible
 * lineups, this checks all of them. Otherwise, it repeatedly starts from a random lineup and moves to
 * better neighbors until there aren't any.
 */
public class MarkovChainOptimizer implements Optimizer<MarkovChainResult> {

  private static final int MIN_LINEUPS_PER_TASK = 1000;
  private static final int MAX_TASKS = 10_000;
  private static final long UPDATE_INTERVAL_MS = 1000;

  // Scores this close are the same, any difference is from floating point rounding
  private static final double TOLERANCE = 1e-9;

  @Override
  public Result optimize(List<String> playersInLineup, LineupTypeEnum lineupType, DataStats battingData,
      Map<String, String> arguments, ProgressTracker progressTracker, MarkovChainResult existingResult)
      throws Exception {
    MarkovChainArgumentParser parsedArguments = new MarkovChainArgumentParser(arguments);

    @SuppressWarnings("unchecked")
    BattingLineupIndexer<BattingLineup> indexer = lineupType.getLineupIndexer(battingData, playersInLineup);
    if (indexer.size() <= 0) {
      throw new IllegalArgumentException("There are no " + lineupType + " lineups for the players provided");
    }

    ExpectedRunsCalculator calculator = new ExpectedRunsCalculator(indexer.getLineup(0).asList(),
        parsedArguments.getInnings(), parsedArguments.getMaxBattersPerInning());
    boolean checkAll = indexer.size() <= parsedArguments.getExhaustiveLimit();
    long total = checkAll ? indexer.size() : parsedArguments.getRestarts();
    Best best = new Best(parsedArguments.isLowestScore(), total, checkAll, progressTracker);

    ExecutorService executor = Executors.newFixedThreadPool(parsedArguments.getThreads());
    try {
      List<Future<?>> futures = new ArrayList<>();
      if (checkAll) {
        long lineupsPerTask = Math.max(MIN_LINEUPS_PER_TASK, total / MAX_TASKS);
        for (long start = 0; start < total; start += lineupsPerTask) {
          final long first = start;
          final long last = Math.min(total, start + lineupsPerTask);
          futures.add(executor.submit(() -> {
            for (long i = first; i < last; i++) {
              BattingLineup lineup = indexer.getLineup(i);
              best.add(lineup, calculator.getExpectedRuns(lineup));
            }
          }));
        }
      } else {
        for (int i = 0; i < total; i++) {
          futures.add(executor.submit(() -> search(indexer, calculator, best)));
        }
      }
      for (Future<?> future : futures) {
        future.get();
      }
    } catch (ExecutionException e) {
      throw new RuntimeException(e.getCause());
    } finally {
      executor.shutdownNow();
    }
    return best.toResult(ResultStatusEnum.COMPLETE);
  }

  /**
   * Hill climb from a random lineup. Stops when we've drawn enough neighbors without improvement that
   * it's very unlikely there are any we haven't tried.
   */
  private static void search(BattingLineupIndexer<BattingLineup> indexer, ExpectedRunsCalculator calculator,
      Best best) {
    long index = ThreadLocalRandom.current().nextLong(indexer.size());
    BattingLineup lineup = indexer.getLineup(index);
    double score = calculator.getExpectedRuns(lineup);

    // Lineups have about size^2 / 2 neighbors
    int maxFailures = 4 * lineup.size() * lineup.size();
    int failures = 0;
    while (failures < maxFailures && !Thread.currentThread().isInterrupted()) {
      Pair<Long, BattingLineup> neighbor = indexer.getRandomNeighbor(index);
      double neighborScore = calculator.getExpectedRuns(neighbor.getSecond());
      if (best.isBetter(neighborScore, score)) {
        index = neighbor.getFirst();
        lineup = neighbor.getSecond();
        score = neighborScore;
        failures = 0;
      } else {
        failures++;
      }
    }
    best.add(lineup, score);
  }

  @Override
  public Result estimate(List<String> playersInLineup, LineupTypeEnum lineupType, DataStats battingData,
      Map<String, String> arguments, MarkovChainResult existingResult) throws Exception {
    // Typical lineups finish in a few seconds
    return new MarkovChainResult(5000);
  }

  @Override
  public Class<? extends Result> getResultClass() {
    return MarkovChainResult.class;
  }

  /**
   * Keeps track of the best lineup found by any thread and reports it
   */
  private static class Best {
    private final long startTimestamp = System.currentTimeMillis();
    private final AtomicLong nextUpdate = new AtomicLong(startTimestamp + UPDATE_INTERVAL_MS);

    private final boolean lowest;
    private final long total;
    private final boolean checkAll;
    private final ProgressTracker progressTracker;

    private final Map<Long, Long> histogram = new HashMap<>();
    private BattingLineup lineup;
    private double score;
    private int matches;
    private long completed;

    Best(boolean lowest, long total, boolean checkAll, ProgressTracker progressTracker) {
      this.lowest = lowest;
      this.total = total;
      this.checkAll = checkAll;
      this.progressTracker = progressTracker;
    }

    boolean isBetter(double newScore, double oldScore) {
      return lowest ? newScore < oldScore - TOLERANCE : newScore > oldScore + TOLERANCE;
    }

    void add(BattingLineup newLineup, double newScore) {
      synchronized (this) {
        completed++;
        if (checkAll) {
          histogram.merge(HistogramUtils.getRunsHistogramKey(newScore), 1L, Long::sum);
        }
        if (lineup == null || isBetter(newScore, score)) {
          lineup = newLineup;
          score = newScore;
          matches = 1;
        } else if (!isBetter(score, newScore)) {
          matches++;
        }
      }

      long now = System.currentTimeMillis();
      long updateDue = nextUpdate.get();
      if (progressTracker != null && now >= updateDue
          && nextUpdate.compareAndSet(updateDue, now + UPDATE_INTERVAL_MS)) {
        progressTracker.updateProgress(toResult(ResultStatusEnum.IN_PROGRESS));
      }
    }

    synchronized Result toResult(ResultStatusEnum status) {
      return new MarkovChainResult(lineup, score, total, completed, System.currentTimeMillis() - startTimestamp,
          status, checkAll ? null : matches, checkAll ? new HashMap<>(histogram) : null);
    }
  }

}
