package com.github.thbrown.softballsim.optimizer.impl.markovchain;

import java.util.Map;

public class MarkovChainArgumentParser {

  public final static String INNINGS = "I";
  public final static String LOWEST_SCORE = "L";
  public final static String RESTARTS = "R";
  public final static String THREADS = "T";

  private final int innings;
  private final boolean lowestScore;
  private final int restarts;
  private final int threads;

  public MarkovChainArgumentParser(Map<String, String> args) {
    innings = Integer.parseInt(args.get(INNINGS));
    lowestScore = Boolean.parseBoolean(args.get(LOWEST_SCORE));
    restarts = Integer.parseInt(args.get(RESTARTS));

    String threadsString = args.get(THREADS);
    if (threadsString == null) {
      threads = Runtime.getRuntime().availableProcessors();
    } else {
      threads = Integer.parseInt(threadsString);
    }
  }

  public int getInnings() {
    return innings;
  }

  public boolean isLowestScore() {
    return lowestScore;
  }

  public int getRestarts() {
    return restarts;
  }

  public int getThreads() {
    return threads;
  }
}
