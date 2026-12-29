package com.github.thbrown.softballsim.cloud;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Optional;
import com.github.thbrown.softballsim.Result;
import com.github.thbrown.softballsim.ResultStatusEnum;
import com.github.thbrown.softballsim.datasource.gcpbuckets.DataSourceGcpBuckets;
import com.github.thbrown.softballsim.util.GsonAccessor;
import com.github.thbrown.softballsim.util.Logger;
import com.github.thbrown.softballsim.util.MiscUtils;
import com.github.thbrown.softballsim.util.StringUtils;
import com.google.cloud.functions.HttpFunction;
import com.google.cloud.functions.HttpRequest;
import com.google.cloud.functions.HttpResponse;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.api.services.compute.Compute;
import com.google.api.services.compute.model.*;
import com.google.common.collect.ImmutableList;
import com.google.api.client.googleapis.json.GoogleJsonResponseException;

/**
 * A GCP function for starting up a preemptible compute instance. Unlike the
 * other functions in this
 * project, this isn't supposed to be called over the public internet. Rather it
 * is called by the
 * start function if the function runtime expires, or by a compute instance shut
 * down script in the
 * case of preemption.
 */
public class GcpFunctionsEntryPointCompute implements HttpFunction {

  final String MACHINE_TYPE = "e2-highcpu-4";
  // Always the newest version of this image. It comes with gcloud, everything else is downloaded when an instance starts.
  final String IMAGE = "projects/debian-cloud/global/images/family/debian-12";

  public static final String NAME_KEY = "name";
  public static final String ZONES_KEY = "zones";

  @Override
  public void service(HttpRequest request, HttpResponse response) throws Exception {
    try {
      // Setup required variables
      Gson gson = GsonAccessor.getInstance().getCustom();
      final String COMPUTE_FUNCTION_ENDPOINT = Optional.ofNullable(System.getenv("COMPUTE_FUNCTION_ENDPOINT"))
          .orElseThrow(() -> new RuntimeException("COMPUTE_FUNCTION_ENDPOINT is not set in the environment"));
      final String JAR_LOCATION = Optional.ofNullable(System.getenv("JAR_LOCATION"))
          .orElseThrow(() -> new RuntimeException("JAR_LOCATION is not set in the environment"));
      final String JRE_LOCATION = Optional.ofNullable(System.getenv("JRE_LOCATION"))
          .orElseThrow(() -> new RuntimeException("JRE_LOCATION is not set in the environment"));
      final String PROJECT = Optional.ofNullable(System.getenv("PROJECT"))
          .orElseThrow(() -> new RuntimeException("PROJECT is not set in the environment"));
      final String PASSWORD_HASH = Optional.ofNullable(System.getenv("PASSWORD_HASH"))
          .orElseThrow(() -> new RuntimeException("PASSWORD_HASH is not set in the environment"));

      // Extract post body into a map for consumption
      byte[] jsonBodyBytes = Optional.ofNullable(request.getInputStream().readAllBytes())
          .orElseThrow(() -> new RuntimeException("Missing POST request body"));
      String jsonBody = new String(jsonBodyBytes, StandardCharsets.UTF_8);
      MapWrapper map = gson.fromJson(jsonBody, MapWrapper.class);

      // Password checking
      String pwd = Optional.ofNullable(map.get(GcpFunctionsEntryPointStart.PASSWORD_KEY)).orElseThrow(() -> {
        try {
          Thread.sleep(1000); // Delay to prevent excessive guessing
        } catch (InterruptedException e) {
        }
        return new RuntimeException("Missing Password");
      });

      String pwdHash = StringUtils.calculateSha256AsHex(pwd.trim());
      if (!pwdHash.equals(PASSWORD_HASH)) {
        throw new RuntimeException("Invalid Password");
      }

      // The "-b" flag is a stringified json object. Gson escapes the double quotes,
      // we don't want it to be stringified here.
      if (map.containsKey("-b")) {
        map.put("-b", map.get("-b").replace("\\\"", "\""));
      }

      String name = map.get(NAME_KEY);
      String[] zones = map.get(ZONES_KEY).split(",");
      zones = Arrays.stream(zones).filter(x -> !StringUtils.isBlank(x)).toArray(String[]::new); // Filter empty strings

      // Remove non-argument keys
      map.remove(GcpFunctionsEntryPointCompute.NAME_KEY);
      map.remove(GcpFunctionsEntryPointCompute.ZONES_KEY);
      map.remove(GcpFunctionsEntryPointStart.PASSWORD_KEY);

      // Don't start a new compute instance if the result is in a terminal state (e.g.
      // COMPLETE, PAUSED, etc...)
      String resultJson = CloudUtils.readBlob(name, DataSourceGcpBuckets.CACHED_RESULTS_BUCKET);
      Result result = gson.fromJson(resultJson, Result.class);
      if (result != null && result.getStatus().isTerminal()) {
        Logger.log("Not starting compute instance, ");
        CloudUtils.send200Success(response,
            "Success - no new compute instance needed, result is in state " + result.getStatus());
        return;
      }

      // We've tried all the compute zones? mark the current result as ERROR
      if (zones.length == 0) {
        Logger.log("ERROR - Zones exhausted");
        String resultJsonOriginal = CloudUtils.readBlob(name, DataSourceGcpBuckets.CACHED_RESULTS_BUCKET);
        String updatedResult = Result.copyWithNewStatusStringOnly(resultJsonOriginal, ResultStatusEnum.ERROR,
            "Cloud resources unavailable, try again later");
        CloudUtils.upsertBlob(updatedResult, name, DataSourceGcpBuckets.CACHED_RESULTS_BUCKET);
        throw new RuntimeException("Zones Exhausted");
      }

      String nextZone = zones[0];
      String[] futureZones = Arrays.copyOfRange(zones, 1, zones.length);

      // Name consists of:
      // 1) lowercased optimization id
      // 2) a random string so unpauses don't fail before the shutdown
      // 3) remaining zones so we can see some basic info about the instance
      final String instanceName = "opt-" + name.toLowerCase() + "-" + MiscUtils.getRandomString(10) + "-"
          + futureZones.length;

      // TODO: retry on failure?

      Operation operation = makeInstance(name, nextZone, PROJECT, MACHINE_TYPE, instanceName,
          JAR_LOCATION, JRE_LOCATION, COMPUTE_FUNCTION_ENDPOINT, map, futureZones, pwd);
      Logger.log(name + " operation: " + operation.getSelfLink());

      // Send the response
      CloudUtils.send200Success(response, "Success - sent compute request start command.");
    } catch (Exception e) {
      Logger.log(e);
      CloudUtils.send400Error(response, e.toString());
    }
  }

  private Operation makeInstance(String optimizationId, String zone, String project, String machineType,
      String instanceName, String jarLocation, String jreLocation, String computeEndpoint, MapWrapper args, String[] futureZones,
      String pwd) throws IOException, GeneralSecurityException {

    String stringArgs = CloudUtils.argMapToShellString(args);
    Logger.log("Starting instance: " + instanceName);

    // Not logged, because the arguments contain an api key
    String startupScript = getStartupScript(stringArgs, instanceName, zone, jarLocation, jreLocation);

    // @formatter:off
      JsonObject jsonObject = new JsonObject();
      for (String key : args.keySet()) {
        jsonObject.add(key, new JsonPrimitive(args.get(key)));
      }
      jsonObject.add(GcpFunctionsEntryPointCompute.NAME_KEY, new JsonPrimitive(optimizationId));
      jsonObject.add(GcpFunctionsEntryPointCompute.ZONES_KEY, new JsonPrimitive(String.join(",", futureZones)));
      jsonObject.add(GcpFunctionsEntryPointStart.PASSWORD_KEY, new JsonPrimitive(pwd)); // TODO: this is pretty sloppy, switch to use service accounts
      Gson gson = GsonAccessor.getInstance().getCustom();
      String jsonPayload = gson.toJson(jsonObject);

      // On shutdown, we'll assume the optimization is incomplete and we'll try to start another compute instance to continue
      // If the optimization is in a terminal state (COMPLETE, ERROR, etc.), this call will not start a new compute instance
      String shutdownScript = new StringBuilder()
      .append("#!/bin/sh\n")
      .append("echo running shutdown script\n")
      //.append("killall -9 java")
      .append("curl -X POST '" + computeEndpoint + "' -N -H 'Content-Type:application/json' --data '" + BashEscape.SHELL_ESCAPE.escape(jsonPayload) + "'\n")
      .toString();

    Instance instance = new Instance();
    instance
      .setName(instanceName)
      .setZone(String.format("projects/%s/zones/%s", project, zone))
      .setMachineType(String.format("projects/%s/zones/%s/machineTypes/%s", project, zone, machineType))
      .setMetadata(new Metadata().setItems(new ImmutableList.Builder<Metadata.Items>()
        .add(new Metadata.Items().setKey("startup-script").setValue(startupScript))
        .add(new Metadata.Items().setKey("shutdown-script").setValue(shutdownScript))
        .add(new Metadata.Items().setKey("optimization-id").setValue(optimizationId)).build()))
      .setDisks(new ImmutableList.Builder<AttachedDisk>()
        .add(new AttachedDisk()
          .setType("PERSISTENT")
          .setBoot(true)
          .setMode("READ_WRITE")
          .setAutoDelete(true)
          .setDeviceName(instanceName)
          .setInitializeParams(new AttachedDiskInitializeParams().setSourceImage(IMAGE))).build())
      .setCanIpForward(false)
      .setNetworkInterfaces(new ImmutableList.Builder<NetworkInterface>()
        .add(new NetworkInterface().setNetwork(String.format("projects/%s/global/networks/default", project))
          .setAccessConfigs(new ImmutableList.Builder<AccessConfig>()
            .add(new AccessConfig()
              .setName("External NAT")
              .setType("ONE_TO_ONE_NAT")).build())).build())
      // The library doesn't have methods for these yet. Without the second one, instances that Google stops are never deleted.
      .setScheduling(new Scheduling().setPreemptible(true).setAutomaticRestart(false)
        .set("provisioningModel", "SPOT").set("instanceTerminationAction", "DELETE"))
      // It is best practice to set the scope to full access (cloud-platform) and control access using IAM
      // https://cloud.google.com/compute/docs/access/service-accounts#accesscopesiam
      .setServiceAccounts(new ImmutableList.Builder<ServiceAccount>()
        .add(new ServiceAccount()
          .setEmail("default")
          .setScopes(new ImmutableList.Builder<String>().add("https://www.googleapis.com/auth/cloud-platform").build())).build());
    
    // @formatter:on

    // Send the request to create the instance
    Compute compute = GcpComputeClientHelper.getComputeInstance();
    return compute.instances().insert(project, zone, instance).execute();

  }

  /**
   * Downloads java and the optimizer, runs it, and deletes the instance. If anything fails, the
   * instance is deleted too, and its shutdown script tries again in the next zone.
   */
  static String getStartupScript(String stringArgs, String instanceName, String zone, String jarLocation,
      String jreLocation) {
    return String.join("\n",
        "#!/bin/bash",
        "export APP_WRITE_LOG_TO_FILE=true",
        "run() {",
        "  mkdir -p /opt/softball-sim/jre && cd /opt/softball-sim || return 1",
        "  for i in 1 2 3 4 5; do",
        "    gcloud storage cp '" + BashEscape.SHELL_ESCAPE.escape(jarLocation) + "' softball-sim.jar &&",
        "      gcloud storage cp '" + BashEscape.SHELL_ESCAPE.escape(jreLocation) + "' jre.tar.gz &&",
        "      tar -xzf jre.tar.gz -C jre --strip-components=1 && break",
        "    echo \"Download failed, retrying in 5 seconds\"",
        "    sleep 5",
        "  done",
        "  echo \"Starting optimizer\"",
        "  jre/bin/java -jar softball-sim.jar " + stringArgs,
        "}",
        "run",
        "echo \"Optimizer exited with $?, deleting this instance\"",
        "gcloud --quiet compute instances delete " + instanceName + " --zone=" + zone,
        "");
  }

}
