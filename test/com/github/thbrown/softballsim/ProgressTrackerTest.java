package com.github.thbrown.softballsim;

import static org.junit.Assert.assertEquals;
import org.apache.commons.cli.DefaultParser;
import org.apache.commons.cli.Options;
import org.junit.Test;
import com.github.thbrown.softballsim.datasource.DataSourceEnum;
import com.github.thbrown.softballsim.datasource.ProgressTracker;
import com.github.thbrown.softballsim.optimizer.EmptyResult;
import com.github.thbrown.softballsim.optimizer.OptimizerEnum;

public class ProgressTrackerTest {
  @Test
  public void keepsTheFinalResultOfAnInstantOptimization() throws Exception {
    ProgressTracker tracker = new ProgressTracker(null, DataSourceEnum.FILE_SYSTEM,
        new DefaultParser().parse(new Options(), new String[0]), null, OptimizerEnum.MONTE_CARLO_EXHAUSTIVE);
    // It took 0 ms, just like the initial result
    tracker.updateProgress(new EmptyResult(OptimizerEnum.MONTE_CARLO_EXHAUSTIVE, ResultStatusEnum.COMPLETE));
    assertEquals(ResultStatusEnum.COMPLETE, tracker.getCurrentResult().getStatus());
  }
}
