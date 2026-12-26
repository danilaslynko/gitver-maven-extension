#!/bin/sh
set -e

# Find Java 21+ in PATH — picks the lowest version >= 21
find_java() {
    best_home=""
    best_ver=0

    IFS=:
    for dir in $PATH; do
        java_bin="$dir/java"
        [ -x "$java_bin" ] || continue
        ver="$("$java_bin" -version 2>&1 | sed -n 's/.*version "\([0-9]*\).*/\1/p' | head -1)"
        [ -z "$ver" ] && continue
        if [ "$ver" -ge 21 ] 2>/dev/null; then
            if [ "$best_ver" -lt 21 ] || [ "$ver" -lt "$best_ver" ]; then
                best_ver="$ver"
                best_home="$(dirname "$dir")"
            fi
            [ "$ver" -eq 21 ] && break
        fi
    done

    printf '%s\n' "$best_home"
}

JAVA_HOME="$(find_java)"

if [ -z "$JAVA_HOME" ]; then
    echo "ERROR: No Java >= 21 found in PATH" >&2
    exit 1
fi

java_ver="$("$JAVA_HOME/bin/java" -version 2>&1 | head -1)"
echo "Using Java at: $JAVA_HOME ($java_ver)"
export JAVA_HOME
exec mvn "$@"
