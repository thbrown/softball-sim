package com.github.thbrown.softballsim.optimizer.impl.markovchain;

import com.github.thbrown.softballsim.Result;
import com.github.thbrown.softballsim.ResultStatusEnum;
import com.github.thbrown.softballsim.lineup.BattingLineup;
import com.github.thbrown.softballsim.optimizer.OptimizerEnum;

public class MarkovChainResult extends Result {

  // Null if every possible lineup was checked
  private final Integer searchesWithBestScore;

  public MarkovChainResult(BattingLineup lineup, double lineupScore, long countTotal, long countCompleted,
      long elapsedTimeMs, ResultStatusEnum status, Integer searchesWithBestScore) {
    super(OptimizerEnum.MARKOV_CHAIN, lineup, lineupScore, countTotal, countCompleted, elapsedTimeMs, status);
    this.searchesWithBestScore = searchesWithBestScore;
  }

  public MarkovChainResult(long estimatedTimeMs) {
    super(OptimizerEnum.MARKOV_CHAIN, estimatedTimeMs);
    this.searchesWithBestScore = null;
  }

  @Override
  public String getHumanReadableDetails() {
    StringBuilder sb = new StringBuilder(super.getHumanReadableDetails());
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
