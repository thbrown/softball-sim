#!/bin/bash
# Deploys the optimizer to softball.app, see src/com/github/thbrown/softballsim/cloud/README.md
#
#   deploy/deploy.sh            builds and deploys the current commit
#   deploy/deploy.sh <commit>   deploys a commit that was built before, for example to roll back
#
# To try something without touching what softball.app uses, deploy a separate copy of the functions with another name:
#
#   NAME=sim-test deploy/deploy.sh
set -euo pipefail
cd "$(dirname "$0")/.."

PROJECT=${PROJECT:-optimum-library-250223}
REGION=${REGION:-us-central1}
BUCKET=${BUCKET:-softball-sim-releases}
NAME=${NAME:-softball-sim}
RUNTIME=java17

# The java version that compute instances use. To change it, copy the name, link and sha256 of a "jre" for linux x64 from adoptium.net
JRE=OpenJDK17U-jre_x64_linux_hotspot_17.0.21.1_2.tar.gz
JRE_URL=https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.21.1%2B2/$JRE
JRE_SHA256=5a092a0bc21de4c3d855480edd7945be9cfe157b38cdb84dac280511893bb009

# Not a function, because then nothing after it runs in the background jobs below with the bash of macOS
GCLOUD=(gcloud --project="$PROJECT" --quiet)
exists() { "${GCLOUD[@]}" storage objects describe "$1" > /dev/null 2>&1; }

if [ $# -eq 0 ] && [ -n "$(git status --porcelain)" ]; then
  echo "There are uncommitted changes. Commit them first, so that we know what's deployed."
  exit 1
fi
COMMIT=$(git rev-parse --short=10 "${1:-HEAD}^{commit}")
JAR_LOCATION=gs://$BUCKET/softball-sim-$COMMIT.jar
JRE_LOCATION=gs://$BUCKET/$JRE
TEMP=$(mktemp -d)
trap 'rm -rf "$TEMP"' EXIT

if ! "${GCLOUD[@]}" storage buckets describe "gs://$BUCKET" > /dev/null 2>&1; then
  echo "== Creating bucket $BUCKET"
  "${GCLOUD[@]}" storage buckets create "gs://$BUCKET" --location="$REGION" \
    --uniform-bucket-level-access --public-access-prevention
fi

if ! exists "$JRE_LOCATION"; then
  echo "== Uploading java"
  curl -fsSL "$JRE_URL" -o "$TEMP/$JRE"
  echo "$JRE_SHA256  $TEMP/$JRE" | shasum -a 256 -c -
  "${GCLOUD[@]}" storage cp "$TEMP/$JRE" "$JRE_LOCATION"
fi

if exists "$JAR_LOCATION"; then
  echo "== $COMMIT is already built"
elif [ $# -gt 0 ]; then
  echo "$COMMIT was never built. Check it out and run this without arguments."
  exit 1
else
  echo "== Testing and building $COMMIT"
  "${GCLOUD[@]}" builds submit --config=deploy/cloudbuild.yml --substitutions="_JAR_LOCATION=$JAR_LOCATION" .
fi

mkdir "$TEMP/source"
"${GCLOUD[@]}" storage cp "$JAR_LOCATION" "$TEMP/source/softball-sim.jar"

# The password is never needed here, only its hash, and that's already on the live functions
PASSWORD_HASH=$("${GCLOUD[@]}" functions describe softball-sim-start --region="$REGION" \
  --format='value(environmentVariables.PASSWORD_HASH)')
[ -n "$PASSWORD_HASH" ] || { echo "softball-sim-start has no PASSWORD_HASH"; exit 1; }
ENDPOINT=https://$REGION-$PROJECT.cloudfunctions.net/$NAME-compute

deploy() {
  local name=$1 entry_point=$2 timeout=$3 memory=$4 env=${5:-}
  if "${GCLOUD[@]}" functions deploy "$NAME-$name" --no-gen2 --region="$REGION" --runtime="$RUNTIME" --trigger-http \
    --entry-point="com.github.thbrown.softballsim.cloud.$entry_point" --source="$TEMP/source" \
    --timeout="$timeout" --memory="$memory" --max-instances=10 --allow-unauthenticated \
    --set-env-vars="PASSWORD_HASH=$PASSWORD_HASH$env" > "$TEMP/$name.log" 2>&1 &&
    # Deploying only warns if this didn't work. Anyone can call the functions, but they check the password.
    "${GCLOUD[@]}" functions add-iam-policy-binding "$NAME-$name" --region="$REGION" --member=allUsers \
      --role=roles/cloudfunctions.invoker >> "$TEMP/$name.log" 2>&1; then
    echo "$name: deployed"
  else
    echo "$name: FAILED"
    cat "$TEMP/$name.log"
    return 1
  fi
}

echo "== Deploying $COMMIT to $NAME"
PIDS=()
deploy compute GcpFunctionsEntryPointCompute 120 256MB \
  ",PROJECT=$PROJECT,COMPUTE_FUNCTION_ENDPOINT=$ENDPOINT,JAR_LOCATION=$JAR_LOCATION,JRE_LOCATION=$JRE_LOCATION" & PIDS+=($!)
deploy start GcpFunctionsEntryPointStart 540 4096MB ",COMPUTE_FUNCTION_ENDPOINT=$ENDPOINT" & PIDS+=($!)
deploy query GcpFunctionsEntryPointQuery 20 256MB & PIDS+=($!)
deploy pause GcpFunctionsEntryPointPause 20 256MB & PIDS+=($!)
FAILED=0
for PID in "${PIDS[@]}"; do wait "$PID" || FAILED=1; done
if [ $FAILED -ne 0 ]; then
  echo "Not everything was deployed. Run this again, or roll back with: deploy/deploy.sh <previous commit>"
  exit 1
fi
echo "Done. Optimizations that start from now on use $COMMIT."
