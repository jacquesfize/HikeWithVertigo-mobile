#!/bin/sh
# Records testdata/dent-de-crolles again, from the version of the web app in web/. Needs Docker and network.
set -e
cd "$(dirname "$0")/../.."
docker build -q -f tools/golden/Dockerfile -t hike-golden . > /dev/null
docker run --rm -v "$PWD/testdata/dent-de-crolles:/out" hike-golden "$@"
