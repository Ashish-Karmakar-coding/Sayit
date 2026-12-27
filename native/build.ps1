# Run from the repository root with CMake, Ninja and NDK r28c.
param([switch]$SkipLibraries)
$ErrorActionPreference="Stop"
$revision="a7a98e0fffed794396b3fbad4dcdbbc184963645"
New-Item -ItemType Directory -Force -Path .work | Out-Null
if (!(Test-Path .work/llama6500)) {
    git clone --depth 1 --branch b6500 https://github.com/ggml-org/llama.cpp.git .work/llama6500
}
if ((git -C .work/llama6500 rev-parse HEAD) -ne $revision) { throw "Unexpected llama.cpp revision" }
$ndk=if ($env:ANDROID_NDK_HOME) {$env:ANDROID_NDK_HOME} else {"$PWD/.work/android-ndk-r28c"}
if (!$SkipLibraries) {
    cmake --fresh -S .work/llama6500 -B .work/armllm -G Ninja "-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-31 -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=OFF -DCMAKE_POSITION_INDEPENDENT_CODE=ON -DGGML_NATIVE=OFF -DGGML_OPENMP=OFF "-DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod" -DLLAMA_BUILD_COMMON=OFF -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_TOOLS=OFF "-DCMAKE_POLICY_VERSION_MINIMUM=3.5"
    if ($LASTEXITCODE) {throw "Configuration failed"}
    cmake --build .work/armllm --target llama -j 8
    if ($LASTEXITCODE) {throw "Library build failed"}
}
$out=".work/agent-libs/arm64-v8a"
New-Item -ItemType Directory -Force -Path $out | Out-Null
& "$ndk/toolchains/llvm/prebuilt/windows-x86_64/bin/clang++.exe" --target=aarch64-linux-android31 -std=c++17 -O3 -DNDEBUG -static-libstdc++ -I.work/llama6500/include -I.work/llama6500/ggml/include native/bridge.cpp .work/armllm/src/libllama.a .work/armllm/ggml/src/libggml.a .work/armllm/ggml/src/libggml-cpu.a .work/armllm/ggml/src/libggml-base.a -llog -ldl "-Wl,-z,max-page-size=16384" -shared -fPIC -s "-Wl,--exclude-libs,ALL" "-Wl,--no-undefined" -o "$out/libsayit.so"
if ($LASTEXITCODE) {throw "Android bridge build failed"}
& "$ndk/toolchains/llvm/prebuilt/windows-x86_64/bin/clang++.exe" --target=aarch64-linux-android31 -std=c++17 -O3 -DNDEBUG -static-libstdc++ -I.work/llama6500/include -I.work/llama6500/ggml/include native/planner.cpp .work/armllm/src/libllama.a .work/armllm/ggml/src/libggml.a .work/armllm/ggml/src/libggml-cpu.a .work/armllm/ggml/src/libggml-base.a -llog -ldl "-Wl,-z,max-page-size=16384" -s -DSAYIT_BENCH -o .work/sayit-bench; exit $LASTEXITCODE
