package com.github.thbrown.softballsim.cloud;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Runs the startup script with fake versions of the commands it uses */
public class StartupScriptTest {
  @Rule
  public TemporaryFolder folder = new TemporaryFolder();

  private String run(boolean canDownload) throws Exception {
    File bin = folder.newFolder("bin");
    File root = folder.newFolder("root");
    File log = folder.newFile("log");
    String fakeJava = "#!/bin/bash\\nprintf \"java\" >> " + log + "; printf \" [%%s]\" \"$@\" >> " + log
        + "; echo >> " + log + "; exit 3\\n";
    // Copies the "bucket's" files. The java archive has one folder, like the real one.
    command(bin, "gcloud", "echo \"gcloud $*\" >> " + log + "\n"
        + "if [ \"$1\" != storage ]; then exit 0; fi\n"
        + (canDownload ? "" : "exit 1\n")
        + "if [[ \"$3\" == *.jar ]]; then touch \"$4\"; exit 0; fi\n"
        + "mkdir -p " + root + "/jdk/bin && printf '" + fakeJava + "' > " + root + "/jdk/bin/java\n"
        + "chmod +x " + root + "/jdk/bin/java && tar -czf \"$4\" -C " + root + " jdk\n");
    command(bin, "sleep", "exit 0\n");

    MapWrapper args = new MapWrapper();
    args.put("-b", "{\"name\":\"it's $HOME\"}");
    String script = GcpFunctionsEntryPointCompute.getStartupScript(CloudUtils.argMapToShellString(args), "opt-1",
        "us-central1-a", "gs://bucket/abc.jar", "gs://bucket/jre.tar.gz")
        .replace("/opt/softball-sim", root + "/app");
    File file = folder.newFile("startup.sh");
    Files.write(file.toPath(), script.getBytes(StandardCharsets.UTF_8));

    ProcessBuilder builder = new ProcessBuilder("bash", file.toString());
    builder.environment().put("PATH", bin + ":" + System.getenv("PATH"));
    Process process = builder.redirectErrorStream(true).redirectOutput(folder.newFile("output")).start();
    assertTrue(process.waitFor(30, TimeUnit.SECONDS));
    return new String(Files.readAllBytes(log.toPath()), StandardCharsets.UTF_8);
  }

  private void command(File bin, String name, String body) throws Exception {
    File file = new File(bin, name);
    Files.write(file.toPath(), ("#!/bin/bash\n" + body).getBytes(StandardCharsets.UTF_8));
    assertTrue(file.setExecutable(true));
  }

  @Test
  public void runsTheOptimizerAndDeletesTheInstance() throws Exception {
    assertEquals("gcloud storage cp gs://bucket/abc.jar softball-sim.jar\n"
        + "gcloud storage cp gs://bucket/jre.tar.gz jre.tar.gz\n"
        + "java [-jar] [softball-sim.jar] [-b] [{\"name\":\"it's $HOME\"}]\n"
        + "gcloud --quiet compute instances delete opt-1 --zone=us-central1-a\n", run(true));
  }

  @Test
  public void deletesTheInstanceIfTheDownloadFails() throws Exception {
    String log = run(false);
    assertFalse(log.contains("java ["));
    assertTrue(log.endsWith("gcloud --quiet compute instances delete opt-1 --zone=us-central1-a\n"));
  }
}
