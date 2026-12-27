package com.github.thbrown.softballsim.optimizer.impl.markovchain;

import java.util.Map;

public class MarkovChainArgumentParser {

  public final static String BATTERS = "B";
  public final static String EXHAUSTIVE_LIMIT = "E";
  public final static String INNINGS = "I";
  public final static String LOWEST_SCORE = "L";
  public final static String RESTARTS = "R";
  public final static String THREADS = "T";

  private final int maxBattersPerInning;
  private final long exhaustiveLimit;
  private final int innings;
  private final boolean lowestScore;
  private final int restarts;
  private final int threads;

  public MarkovChainArgumentParser(Map<String, String> args) {
    maxBattersPerInning = Integer.parseInt(args.get(BATTERS));
    exhaustiveLimit = Long.parseLong(args.get(EXHAUSTIVE_LIMIT));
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

  public int getMaxBattersPerInning() {
    return maxBattersPerInning;
  }

  public long getExhaustiveLimit() {
    return exhaustiveLimit;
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
