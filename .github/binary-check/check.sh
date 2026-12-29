#!/usr/bin/env bash
# Checks the built plugin jar against the API of the supported Paper versions. The build compiles
# against the oldest one; this finds what a newer one removed or changed.
# Run after "mvn package", with Java 25: .github/binary-check/check.sh
set -euo pipefail
cd "$(dirname "$0")/../.."

PAPER_VERSIONS="1.21.1-R0.1-SNAPSHOT 1.21.4-R0.1-SNAPSHOT 1.21.11-R0.1-SNAPSHOT 26.3.build.278-stable"

VERSION="$(grep -m1 -E '^    <version>' pom.xml | sed -E 's|.*<version>(.*)</version>.*|\1|')"
mkdir -p target/binary-check
for PAPER in $PAPER_VERSIONS; do
  LIST="target/binary-check/paper-api-$PAPER.txt"
  mvn -B -q -f .github/binary-check/pom.xml \
    org.apache.maven.plugins:maven-dependency-plugin:3.8.1:build-classpath \
    -Dpaper.version="$PAPER" -Dmdep.outputFile="$PWD/$LIST.path" -Dmdep.pathSeparator='|'
  tr '|' '\n' < "$LIST.path" > "$LIST"
  java .github/binary-check/BinCheck.java de/withfriends/ "target/withfriends-$VERSION.jar" "$LIST"
done
