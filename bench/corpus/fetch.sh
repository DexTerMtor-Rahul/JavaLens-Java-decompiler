#!/usr/bin/env sh
# Downloads a public benchmark corpus from Maven Central into bench/corpus/data (git-ignored).
# Usage: sh bench/corpus/fetch.sh    then: ./gradlew :bench:speedGate -Pcorpus=bench/corpus/data
set -e
dest="$(dirname "$0")/data"
mkdir -p "$dest"
for a in \
  com/google/guava/guava/33.3.1-jre/guava-33.3.1-jre.jar \
  org/springframework/spring-core/6.1.14/spring-core-6.1.14.jar \
  org/springframework/spring-context/6.1.14/spring-context-6.1.14.jar \
  org/springframework/spring-beans/6.1.14/spring-beans-6.1.14.jar \
  com/fasterxml/jackson/core/jackson-databind/2.18.1/jackson-databind-2.18.1.jar \
  org/hibernate/orm/hibernate-core/6.6.2.Final/hibernate-core-6.6.2.Final.jar \
  org/apache/commons/commons-lang3/3.17.0/commons-lang3-3.17.0.jar \
  org/apache/tomcat/embed/tomcat-embed-core/10.1.31/tomcat-embed-core-10.1.31.jar
do
  f="$dest/$(basename "$a")"
  [ -f "$f" ] || { echo "Downloading $a"; curl -fsSL "https://repo.maven.apache.org/maven2/$a" -o "$f"; }
done
ls -l "$dest"
