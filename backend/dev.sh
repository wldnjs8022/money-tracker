#!/bin/sh
# Starts the API for local development on port 8080 (Vite proxies /api here).
# Uses JAVA_HOME when set, otherwise looks for a JDK 21+ in the usual macOS places.
cd "$(dirname "$0")" || exit 1
if [ -z "$JAVA_HOME" ]; then
  for candidate in \
    "$(/usr/libexec/java_home -v 21+ 2>/dev/null)" \
    /opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home \
    /opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home \
    /usr/local/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home; do
    if [ -n "$candidate" ] && [ -x "$candidate/bin/java" ]; then
      JAVA_HOME="$candidate"
      export JAVA_HOME
      break
    fi
  done
fi
[ $# -eq 0 ] && set -- bootRun
# ./backend/dev.sh jar [args]: runs the bundled jar (from bootJar -PwithFrontend) with the same JDK,
# from backend/ so it reads backend/.env. Out of memory, the JVM exits instead of limping on with
# dead threads, so whatever supervises it (systemd, Docker) can start it again.
if [ "$1" = "jar" ]; then
  shift
  for f in build/libs/*.jar; do
    case "$f" in *-plain.jar) ;; *) JAR="$f" ;; esac
  done
  if [ -z "$JAR" ] || [ ! -f "$JAR" ]; then
    echo "No jar in backend/build/libs. Build it first: npm --prefix frontend run build && ./backend/dev.sh bootJar -PwithFrontend" >&2
    exit 1
  fi
  exec "${JAVA_HOME:+$JAVA_HOME/bin/}java" -XX:+ExitOnOutOfMemoryError -jar "$JAR" "$@"
fi
exec ./gradlew "$@" --console=plain
