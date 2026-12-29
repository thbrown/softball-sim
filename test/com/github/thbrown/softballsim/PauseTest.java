package com.github.thbrown.softballsim;

import static org.junit.Assert.assertEquals;
import java.io.File;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class PauseTest {
  @Rule
  public TemporaryFolder folder = new TemporaryFolder();

  @Test
  public void pausingEndsTheProgramBeforeTheOptimizerIsDone() throws Exception {
    File flag = folder.newFile("flag");
    Files.write(flag.toPath(), "HALT".getBytes());
    // This takes a few seconds, and we pause after 0.1
    String[] args = {"-o", "MONTE_CARLO_EXHAUSTIVE", "-l",
        "1OiRCCmrn16iyK,Nelly,1CV6WRyspDjA7Z,1MPJ24EEyS0g6p,00000000000001,0000000000000f,0000000000000k", "-I", "7",
        "-t", "0", "-G", "4000", "-f", "-i", "100", "-x", flag.getPath()};
    AtomicInteger cleanups = new AtomicInteger();
    Result result = SoftballSim.mainInternal(args, cleanups::incrementAndGet);
    assertEquals(1, cleanups.get());
    assertEquals(ResultStatusEnum.PAUSED, result.getStatus());
  }
}
