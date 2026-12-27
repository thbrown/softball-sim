package com.github.thbrown.softballsim;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.apache.commons.math3.stat.descriptive.SummaryStatistics;
import org.junit.Test;
import com.github.thbrown.softballsim.data.gson.DataPlayer;
import com.github.thbrown.softballsim.data.gson.DataStats;
import com.github.thbrown.softballsim.helpers.LineupTypeTestInfo;
import com.github.thbrown.softballsim.lineup.BattingLineup;
import com.github.thbrown.softballsim.lineup.StandardBattingLineup;
import com.github.thbrown.softballsim.lineupindexer.BattingLineupIndexer;
import com.github.thbrown.softballsim.lineupindexer.LineupTypeEnum;
import com.github.thbrown.softballsim.optimizer.impl.markovchain.ExpectedRunsCalculator;
import com.github.thbrown.softballsim.optimizer.impl.markovchain.MarkovChainResult;
import com.github.thbrown.softballsim.optimizer.impl.montecarloexhaustive.HitGenerator;
import com.github.thbrown.softballsim.optimizer.impl.montecarloexhaustive.MonteCarloGameSimulation;
import com.github.thbrown.softballsim.util.GsonAccessor;
import com.github.thbrown.softballsim.util.HistogramUtils;

public class MarkovChainTest {

  @Test
  public void homerunOrOutHitterMatchesClosedForm() {
    // With a homerun probability of p, runs per inning is the expected number of homeruns before the
    // third out: 3p / (1 - p)
    DataStats stats = GsonAccessor.getInstance().getCustom().fromJson(
        "{players:[{id:'a',name:'a',gender:'M'}],teams:[{id:'t',name:'t',games:[{id:'g',lineup:['a'],plateAppearances:["
            + "{id:'1',playerId:'a',result:'HRo'},{id:'2',playerId:'a',result:'HRi'},{id:'3',playerId:'a',result:'Out'}"
            + "]}]}]}",
        DataStats.class);
    List<DataPlayer> players = Collections.singletonList(stats.getPlayerById("a"));
    double runs = new ExpectedRunsCalculator(players, 7, 1000).getExpectedRuns(new StandardBattingLineup(players));
    assertEquals(7 * 6, runs, 1e-6);

    // If only one batter is allowed each inning, runs per inning is just the homerun probability
    double cappedRuns = new ExpectedRunsCalculator(players, 7, 1).getExpectedRuns(new StandardBattingLineup(players));
    assertEquals(7 * 2.0 / 3, cappedRuns, 1e-9);
  }

  @Test
  public void matchesSimulationForAllLineupTypes() throws Exception {
    DataStats stats = getStats();
    for (LineupTypeEnum lineupType : LineupTypeEnum.values()) {
      // 11 players includes alternating lineups where one gender has an extra player
      for (int size : new int[] {10, 11}) {
        List<String> players = LineupTypeTestInfo.getInstance().getTestLineup(lineupType, size, stats);
        BattingLineupIndexer<?> indexer = lineupType.getLineupIndexer(stats, players);
        BattingLineup lineup = indexer.getLineup(indexer.size() / 3);

        HitGenerator hitGenerator = new HitGenerator(lineup.asList());
        SummaryStatistics simulated = new SummaryStatistics();
        for (int i = 0; i < 300000; i++) {
          simulated.addValue(MonteCarloGameSimulation.simulateGame(lineup, 7, hitGenerator));
        }

        double standardError = simulated.getStandardDeviation() / Math.sqrt(simulated.getN());
        double calculated = new ExpectedRunsCalculator(lineup.asList(), 7, 1000).getExpectedRuns(lineup);
        assertEquals(lineupType + " with " + size + " players", simulated.getMean(), calculated, 5 * standardError);
      }
    }
  }

  @Test
  public void searchFindsBestAndWorstOfAllLineups() throws Exception {
    // 9! lineups is over the limit for checking all of them, so the optimizer has to search
    DataStats stats = getStats();
    List<String> players = LineupTypeTestInfo.getInstance().getTestLineup(LineupTypeEnum.STANDARD, 9, stats);
    BattingLineupIndexer<?> indexer = LineupTypeEnum.STANDARD.getLineupIndexer(stats, players);
    ExpectedRunsCalculator calculator = new ExpectedRunsCalculator(indexer.getLineup(0).asList(), 7, 30);
    double[] scores = LongStream.range(0, indexer.size()).parallel()
        .mapToDouble(i -> calculator.getExpectedRuns(indexer.getLineup(i))).sorted().toArray();

    MarkovChainResult searched = (MarkovChainResult) optimize(players, "0");
    assertEquals(scores[scores.length - 1], searched.getLineupScore(), 1e-8);
    assertNull("Only show a histogram if every lineup was checked", searched.getHistogram());

    // Raise the limit so all of them are checked
    MarkovChainResult checkedAll = (MarkovChainResult) optimize(players, "0", "-E", String.valueOf(scores.length));
    assertEquals(scores[scores.length - 1], checkedAll.getLineupScore(), 1e-8);
    assertEquals(Arrays.stream(scores).boxed()
        .collect(Collectors.groupingBy(HistogramUtils::getRunsHistogramKey, Collectors.counting())),
        checkedAll.getHistogram());

    assertEquals(scores[0], optimize(players, "0", "-L").getLineupScore(), 1e-8);
  }

  @Test
  public void resultHasValidLineupForAllLineupTypes() throws Exception {
    DataStats stats = getStats();
    for (LineupTypeEnum lineupType : LineupTypeEnum.values()) {
      List<String> players = LineupTypeTestInfo.getInstance().getTestLineup(lineupType, 10, stats);
      Result result = optimize(players, lineupType.name());
      assertEquals(ResultStatusEnum.COMPLETE, result.getStatus());
      assertEquals(10, result.getLineup().asListOfIds().stream().distinct().count());
      assertTrue(players.containsAll(result.getLineup().asListOfIds()));
    }
  }

  private static Result optimize(List<String> players, String lineupType, String... extra) throws Exception {
    String[] args = {"-o", "MARKOV_CHAIN", "-l", String.join(",", players), "-t", lineupType, "-f"};
    String[] allArgs = new String[args.length + extra.length];
    System.arraycopy(args, 0, allArgs, 0, args.length);
    System.arraycopy(extra, 0, allArgs, args.length, extra.length);
    return SoftballSim.mainInternal(allArgs);
  }

  private static DataStats getStats() throws Exception {
    String json = new String(Files.readAllBytes(Paths.get("./stats/exampleData.json")));
    return GsonAccessor.getInstance().getCustom().fromJson(json, DataStats.class);
  }

}
