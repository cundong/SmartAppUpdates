# ApkPatchLibraryServer

`ApkPatchLibraryServer` 是本地 Java + JNI 命令行工具，生成和应用与 Android
客户端兼容的 `BSDIFF40` 补丁。它不是网络服务，不包含固定 APK 路径。

## 环境

- JDK 17
- macOS 或 Linux
- 系统 C 编译器（macOS 使用 `/usr/bin/gcc`，实际为 Apple Clang）
- 项目自带 Gradle Wrapper

## 命令

在仓库根目录执行。将示例中的路径替换为实际 APK 的绝对路径；不需要指定版本的淘宝 APK。

```bash
./gradlew :server:build

java -jar ApkPatchLibraryServer/build/libs/ApkPatchLibraryServer-2.0-all.jar \
  diff /path/to/old.apk /path/to/new.apk /path/to/update.patch

java -jar ApkPatchLibraryServer/build/libs/ApkPatchLibraryServer-2.0-all.jar \
  patch /path/to/old.apk /path/to/rebuilt.apk /path/to/update.patch

cmp /path/to/new.apk /path/to/rebuilt.apk
```

参数顺序固定：

```text
diff  <old> <new> <patch>
patch <old> <new> <patch>
```

输入必须是存在、可读、非空的普通文件。输出父目录必须已存在且可写；为防止误覆盖，
输出文件必须尚不存在，并且不能与任一输入指向同一文件。CLI 在输出文件旁为每次调用创建独立的临时目录。成功后通过硬链接原子发布结果；
超时或中断时，父进程等 worker 完全退出，再清理该目录中的部分输出和 JNI 库。

公开退出码：

| 退出码 | 含义 |
| ---: | --- |
| `0` | 成功 |
| `64` | 命令或参数数量错误 |
| `66` | 输入路径无效 |
| `70` | native worker 加载或执行失败 |
| `73` | 输出路径无效或已存在 |
| `124` | 超时，worker 已终止 |

原始 bsdiff 实现会在部分错误上直接结束进程，因此 CLI 把 native 调用隔离到子
JVM，并将其非零结果统一映射为 `70`。

## 构建与验证

```bash
./gradlew :server:clean :server:e2eTest
./gradlew :server:build
```

`e2eTest` 在独立 JVM 中生成确定性小文件，执行完整的 `diff -> patch`，逐字节比较结果，
并验证已有输出不会被覆盖、native 失败不残留目标或临时文件。`distributionE2e` 还会复制
`installDist` 到新目录，通过分发脚本再跑同一闭环。`check` 和 `build` 自动执行两套测试。

native 产物位于：

- macOS：`build/native/libApkPatchLibraryServer.dylib`
- Linux：`build/native/libApkPatchLibraryServer.so`

可执行 JAR 主类是 `com.cundong.cli.ApkPatchCli`。原生库已打进 JAR，运行时会提取到
进程私有临时目录。JAR 和 `installDist`/ZIP 可以搬到相同操作系统和 JVM 架构的主机使用。
公开 CI 会用上面这个文件名找到 JAR，再在临时目录里运行 `diff` 和 `patch` 并比较还原结果。

Patch and bzip2 sources are shared with the Android library. The CLI remains generic;
`./gradlew -PsampleFixture=taobao verifyFixtures` runs the real Taobao pair from `Apks/fixtures.json`.

CLI 可在命令前加 `--timeout-seconds N`（1–86400，默认 900）。超时与中断会回收 worker，失败不发布输出。
