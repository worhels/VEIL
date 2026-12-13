#!/bin/sh
set -eu
java_cmd=java
if [ -n "${JAVA_HOME:-}" ]; then java_cmd="$JAVA_HOME/bin/java"; fi
base=$(CDPATH= cd -P "$(dirname "$0")" && pwd)
exec "$java_cmd" -classpath "$base/gradle/wrapper/gradle-wrapper.jar" org.gradle.wrapper.GradleWrapperMain "$@"
