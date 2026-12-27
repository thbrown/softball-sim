package com.github.thbrown.softballsim.optimizer.impl.markovchain;

import java.util.Map;
import com.github.thbrown.softballsim.Result;
import com.github.thbrown.softballsim.ResultStatusEnum;
import com.github.thbrown.softballsim.lineup.BattingLineup;
import com.github.thbrown.softballsim.optimizer.OptimizerEnum;
import com.github.thbrown.softballsim.util.HistogramUtils;

public class MarkovChainResult extends Result {

  // Null if every possible lineup was checked
  private final Integer searchesWithBestScore;

  // Null unless every possible lineup was checked, see HistogramUtils.buildRunsHistogram
  private final Map<Long, Long> histogram;

  public MarkovChainResult(BattingLineup lineup, double lineupScore, long countTotal, long countCompleted,
      long elapsedTimeMs, ResultStatusEnum status, Integer searchesWithBestScore,
      Map<Long, Long> histogram) {
    super(OptimizerEnum.MARKOV_CHAIN, lineup, lineupScore, countTotal, countCompleted, elapsedTimeMs, status);
    this.searchesWithBestScore = searchesWithBestScore;
    this.histogram = histogram;
  }

  public MarkovChainResult(long estimatedTimeMs) {
    super(OptimizerEnum.MARKOV_CHAIN, estimatedTimeMs);
    this.searchesWithBestScore = null;
    this.histogram = null;
  }

  public Map<Long, Long> getHistogram() {
    return histogram;
  }

  @Override
  public String getHumanReadableDetails() {
    StringBuilder sb = new StringBuilder(super.getHumanReadableDetails());
    if (histogram != null) {
      sb.append(HistogramUtils.buildRunsHistogram(histogram));
      sb.append("\n");
      sb.append("\n");
    }
    if (getLineup() != null) {
      if (searchesWithBestScore == null) {
        sb.append("Checked ").append(getCountCompleted()).append(" of ").append(getCountTotal())
            .append(" possible lineups");
      } else {
        sb.append(searchesWithBestScore).append(" of ").append(getCountCompleted())
            .append(" independent searches ended with this score");
      }
    }
    return sb.toString();
  }

}
