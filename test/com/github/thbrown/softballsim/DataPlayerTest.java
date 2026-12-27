package com.github.thbrown.softballsim;

import static org.junit.Assert.assertEquals;
import org.junit.Test;
import com.github.thbrown.softballsim.data.gson.DataPlayer;
import com.github.thbrown.softballsim.data.gson.DataStats;
import com.github.thbrown.softballsim.util.GsonAccessor;

public class DataPlayerTest {

  @Test
  public void calledThirdStrikeIsOneOut() {
    DataStats stats = GsonAccessor.getInstance().getCustom().fromJson(
        "{players:[{id:'a',name:'a',gender:'M'}],teams:[{id:'t',name:'t',games:[{id:'g',lineup:['a'],plateAppearances:["
            + "{id:'1',playerId:'a',result:'\uA7B0'},{id:'2',playerId:'a',result:'K'},{id:'3',playerId:'a',result:'1B'}"
            + "]}]}]}",
        DataStats.class);
    DataPlayer player = stats.getPlayerById("a");
    assertEquals(2, player.getStrikeoutCount());
    assertEquals(2, player.getOutCount());
    assertEquals(1.0 / 3, player.getBattingAverage(), 1e-9);
  }

}
