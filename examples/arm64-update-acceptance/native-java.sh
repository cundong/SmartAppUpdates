if [[ -n "${SAU_JAVA_HOME:-}" ]]; then
 export JAVA_HOME="$SAU_JAVA_HOME"
elif [[ -x /opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home/bin/java ]]; then
 export JAVA_HOME=/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home
fi
if [[ -n "${JAVA_HOME:-}" ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
jarch=$(java -XshowSettings:properties -version 2>&1 | awk '$1=="os.arch"{print $3}')
[[ "$jarch" == aarch64 || "$jarch" == arm64 ]] || { echo "Requires ARM64 Java 17+ (set SAU_JAVA_HOME)" >&2; exit 2; }
