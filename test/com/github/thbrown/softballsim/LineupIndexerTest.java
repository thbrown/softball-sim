package com.github.thbrown.softballsim;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import com.github.thbrown.softballsim.data.gson.DataPlayer;
import com.github.thbrown.softballsim.data.gson.DataStats;
import com.github.thbrown.softballsim.lineup.BattingLineup;
import com.github.thbrown.softballsim.lineup.StandardBattingLineup;
import com.github.thbrown.softballsim.util.GsonAccessor;
import com.github.thbrown.softballsim.util.Logger;
import com.github.thbrown.softballsim.*;
import com.github.thbrown.softballsim.lineupindexer.*;
import com.github.thbrown.softballsim.datasource.*;
import com.github.thbrown.softballsim.helpers.LineupTypeTestInfo;
import org.apache.commons.cli.*;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import org.apache.commons.math3.util.Pair;

public class LineupIndexerTest {

  @Test
  public void lineupIndexRoundTrip() throws IOException, InterruptedException {
    // Get data from file system
    CommandLineOptions commandLineOptions = CommandLineOptions.getInstance();
    Options commonOptions = commandLineOptions.getOptionsForFlags(DataSourceEnum.FILE_SYSTEM, null);
    CommandLine commonCmd = commandLineOptions.parse(commonOptions, new String[0], true);
    DataStats stats = DataSourceEnum.FILE_SYSTEM.getData(commonCmd);

    for (LineupTypeEnum lineupType : LineupTypeEnum.values()) {
      List<String> players = LineupTypeTestInfo.getInstance().getTestLineup(lineupType, 10, stats);

      BattingLineupIndexer indexer = lineupType.getLineupIndexer(stats, players);
      Logger.log(lineupType + " (" + indexer.size() + ")");

      for (int i = 0; i < indexer.size(); i++) {
        long index = i;// ThreadLocalRandom.current().nextLong(indexer.size());

        BattingLineup lineup = indexer.getLineup(index);

        long roundTripIndex = indexer.getIndex(lineup);

        BattingLineup lineup2 = indexer.getLineup(roundTripIndex);

        assertEquals("The index before getLineup/getIndex lookup did not match the index after for " + lineupType
            + " on index " + index, index, roundTripIndex);
      }
    }
  }


  @Test
  public void lineupRandomNeighborTest() throws IOException, InterruptedException {
    // Get data from file system
    CommandLineOptions commandLineOptions = CommandLineOptions.getInstance();
    Options commonOptions = commandLineOptions.getOptionsForFlags(DataSourceEnum.FILE_SYSTEM, null);
    CommandLine commonCmd = commandLineOptions.parse(commonOptions, new String[0], true);
    DataStats stats = DataSourceEnum.FILE_SYSTEM.getData(commonCmd);

    for (LineupTypeEnum lineupType : LineupTypeEnum.values()) {
      List<String> players = LineupTypeTestInfo.getInstance().getTestLineup(lineupType, 10, stats);

      BattingLineupIndexer indexer = lineupType.getLineupIndexer(stats, players);
      Logger.log(lineupType);
      for (int i = 0; i < indexer.size(); i++) {
        BattingLineup lineup = indexer.getLineup(i);
        Pair<Long, BattingLineup> comparisonPair = indexer.getRandomNeighbor(indexer.getIndex(lineup));
        BattingLineup comparisonLineup = comparisonPair.getSecond();
        assertNotEquals("Random neighbor returned the exact same lineup " + lineupType, lineup, comparisonLineup);
      }
    }
  }

  @Test
  public void neighborsCoverEverySingleChange() throws IOException {
    String json = new String(Files.readAllBytes(Paths.get("./stats/exampleData.json")));
    DataStats stats = GsonAccessor.getInstance().getCustom().fromJson(json, DataStats.class);
    LineupTypeEnum lineupType = LineupTypeEnum.NO_CONSECUTIVE_FEMALES_AND_NO_THREE_CONSECUTIVE_MALES;

    // 6 males and 4 females
    List<String> players = LineupTypeTestInfo.getInstance().getTestLineup(lineupType, 10, stats);
    BattingLineupIndexer<BattingLineup> indexer = lineupType.getLineupIndexer(stats, players);

    // Test an index on both sides of the cutoff between male first and female first
    for (long index : new long[] {indexer.size() / 3, indexer.size() * 2 / 3}) {
      Set<Long> neighbors = new HashSet<>();
      for (int i = 0; i < 5000; i++) {
        Pair<Long, BattingLineup> neighbor = indexer.getRandomNeighbor(index);
        assertEquals(neighbor.getFirst().longValue(), indexer.getIndex(neighbor.getSecond()));
        neighbors.add(neighbor.getFirst());
      }
      // 15 male swaps + 6 female swaps + 4 ways to move a pair of males + 1 change of who bats first
      assertEquals(26, neighbors.size());
    }
  }

  // @Test // Memory issues, need the opposite of a Bloom filter, whatever that is
  public void lineupsAreUnique() throws IOException, InterruptedException {
    // Get data from file system
    CommandLineOptions commandLineOptions = CommandLineOptions.getInstance();
    Options commonOptions = commandLineOptions.getOptionsForFlags(DataSourceEnum.FILE_SYSTEM, null);
    CommandLine commonCmd = commandLineOptions.parse(commonOptions, new String[0], true);
    DataStats stats = DataSourceEnum.FILE_SYSTEM.getData(commonCmd);

    for (LineupTypeEnum lineupType : LineupTypeEnum.values()) {
      List<String> players = LineupTypeTestInfo.getInstance().getTestLineup(lineupType, 10, stats);

      BattingLineupIndexer indexer = lineupType.getLineupIndexer(stats, players);
      Logger.log(lineupType + " (" + indexer.size() + ")");

      Set<BattingLineup> duplicateChecker = new HashSet<>();

      for (int i = 0; i < indexer.size(); i++) {
        long index = i;
        BattingLineup lineup = indexer.getLineup(index);
        if (duplicateChecker.contains(lineup)) {
          throw new RuntimeException("Lineup was seen twice! " + i + " " + lineup);
        }
        duplicateChecker.add(lineup);
      }
    }

  }
}
