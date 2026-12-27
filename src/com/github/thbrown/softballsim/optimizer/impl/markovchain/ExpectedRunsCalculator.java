package com.github.thbrown.softballsim.optimizer.impl.markovchain;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import com.github.thbrown.softballsim.data.gson.DataPlayer;
import com.github.thbrown.softballsim.lineup.AlternatingBattingLineup;
import com.github.thbrown.softballsim.lineup.BattingLineup;
import com.github.thbrown.softballsim.optimizer.impl.montecarloexhaustive.BasesUtil;
import com.github.thbrown.softballsim.optimizer.impl.montecarloexhaustive.BasesUtil.BasesState;

/**
 * Calculates the mean number of runs a lineup scores in a game, without simulating any games.
 * 
 * This is the value that averaging
 * {@link com.github.thbrown.softballsim.optimizer.impl.montecarloexhaustive.MonteCarloGameSimulation}
 * converges to. Both use the same rules: hits (and walks) advance every runner by the number of bases
 * the hit was worth, and runners don't move on an out.
 * 
 * At any point in an inning there are only 24 possible situations (0-2 outs and a runner on or off of
 * each base). We keep the probability of being in each one and update those probabilities batter by
 * batter until it's all but certain that the inning is over, or the maximum number of batters is
 * reached.
 * 
 * Instances are immutable, so they can be shared between threads.
 */
public class ExpectedRunsCalculator {

  private static final int BASES_STATES = 8;
  private static final int STATES = BASES_STATES * 3;
  private static final int MAX_BASES = 4;

  // Stop once the chance that the inning is still going is less than this
  private static final double NEGLIGIBLE_PROBABILITY = 1e-12;

  // Indexed by [bases earned by the hit][bases state before the hit]
  private static final int[][] BASES_AFTER_HIT = new int[MAX_BASES + 1][BASES_STATES];
  private static final int[][] RUNS_ON_HIT = new int[MAX_BASES + 1][BASES_STATES];

  static {
    for (int hit = 1; hit <= MAX_BASES; hit++) {
      for (int i = 0; i < BASES_STATES; i++) {
        BasesState bases = new BasesState();
        bases.first = (i & 1) != 0;
        bases.second = (i & 2) != 0;
        bases.third = (i & 4) != 0;
        RUNS_ON_HIT[hit][i] = BasesUtil.updateRunsAndBasesAfterHit(hit, bases);
        BASES_AFTER_HIT[hit][i] = (bases.first ? 1 : 0) | (bases.second ? 2 : 0) | (bases.third ? 4 : 0);
      }
    }
  }

  private final int innings;
  private final int maxBattersPerInning;

  // Player id to the probability of each outcome, indexed by bases earned (0 is an out)
  private final Map<String, double[]> outcomes = new HashMap<>();

  /**
   * @param maxBattersPerInning - The inning ends after this many batters, even if there are fewer than
   *        three outs
   */
  public ExpectedRunsCalculator(List<DataPlayer> players, int innings, int maxBattersPerInning) {
    this.innings = innings;
    this.maxBattersPerInning = maxBattersPerInning;
    for (DataPlayer player : players) {
      double[] outcome = {
          player.getOutCount() + player.getSacCount(),
          player.getSingleCount() + player.getWalkCount(),
          player.getDoubleCount(),
          player.getTripleCount(),
          player.getHomerunCount()};
      double total = Arrays.stream(outcome).sum();
      if (total == 0) {
        throw new IllegalArgumentException("Player " + player.getName() + " (" + player.getId()
            + ") has no plate appearances, so there is nothing to base their expected performance on");
      }
      for (int i = 0; i < outcome.length; i++) {
        outcome[i] /= total;
      }
      outcomes.put(player.getId(), outcome);
    }
  }

  public double getExpectedRuns(BattingLineup lineup) {
    int cycle = getCycleLength(lineup);
    double[][] batters = new double[cycle][];
    for (int i = 0; i < cycle; i++) {
      batters[i] = outcomes.get(lineup.getBatter(i).getId());
    }

    // Results for an inning depend only on who leads off, so calculate each of those at most once
    double[] runsByLeadoff = new double[cycle];
    double[][] nextLeadoffByLeadoff = new double[cycle][];

    // Probability that each batter leads off the current inning
    double[] leadoff = new double[cycle];
    leadoff[0] = 1;

    double runs = 0;
    for (int inning = 0; inning < innings; inning++) {
      double[] nextLeadoff = new double[cycle];
      for (int i = 0; i < cycle; i++) {
        if (leadoff[i] == 0) {
          continue;
        }
        if (nextLeadoffByLeadoff[i] == null) {
          nextLeadoffByLeadoff[i] = new double[cycle];
          runsByLeadoff[i] = playInning(batters, i, nextLeadoffByLeadoff[i]);
        }
        runs += leadoff[i] * runsByLeadoff[i];
        for (int j = 0; j < cycle; j++) {
          nextLeadoff[j] += leadoff[i] * nextLeadoffByLeadoff[i][j];
        }
      }
      leadoff = nextLeadoff;
    }
    return runs;
  }

  /**
   * @param nextLeadoff - Output. Populated with the probability of each batter leading off the next
   *        inning
   * @return the expected number of runs scored in the inning
   */
  private double playInning(double[][] batters, int leadoff, double[] nextLeadoff) {
    double[] states = new double[STATES];
    states[0] = 1;
    double runs = 0;
    double inningNotOver = 1;
    int batter = leadoff;
    for (int i = 0; i < maxBattersPerInning && inningNotOver > NEGLIGIBLE_PROBABILITY; i++) {
      double[] outcome = batters[batter];
      double[] newStates = new double[STATES];
      double thirdOut = 0;
      for (int state = 0; state < STATES; state++) {
        double probability = states[state];
        if (probability == 0) {
          continue;
        }
        int bases = state % BASES_STATES;
        int outsOffset = state - bases;

        if (state + BASES_STATES < STATES) {
          newStates[state + BASES_STATES] += probability * outcome[0];
        } else {
          thirdOut += probability * outcome[0];
        }

        for (int hit = 1; hit <= MAX_BASES; hit++) {
          double hitProbability = probability * outcome[hit];
          newStates[outsOffset + BASES_AFTER_HIT[hit][bases]] += hitProbability;
          runs += hitProbability * RUNS_ON_HIT[hit][bases];
        }
      }
      states = newStates;
      inningNotOver -= thirdOut;
      batter = (batter + 1) % batters.length;
      nextLeadoff[batter] += thirdOut;
    }
    nextLeadoff[batter] += inningNotOver;
    return runs;
  }

  /**
   * The number of batters before the batting order repeats. When genders alternate and there are more
   * players of one gender than the other, players in the smaller group bat more often. So, this may be
   * more than the number of players.
   */
  private static int getCycleLength(BattingLineup lineup) {
    if (lineup instanceof AlternatingBattingLineup) {
      int a = ((AlternatingBattingLineup) lineup).getGroupA().size();
      int b = ((AlternatingBattingLineup) lineup).getGroupB().size();
      int leastCommonMultiple = a;
      while (leastCommonMultiple % b != 0) {
        leastCommonMultiple += a;
      }
      return leastCommonMultiple * 2;
    }
    return lineup.size();
  }

}
