# Sayit local planner · Android alpha

The local planner is optional. The signed alpha uses Qwen3-1.7B Q4_K_M with four CPU threads. Existing direct commands, audio capture, screenshots and reminder parsing remain independent. New proposals use one typed operation per turn. All model-proposed writes require a review tap.

## Moto Edge 50 Neo measurements

Tested on the physical ARM64 phone with Android 16 and about 7.26 GiB of usable system RAM. Both models used the same static English instructions, 1,024-token context, 64 generated token limit, non-thinking prompt, constrained grammar, greedy decoding and 24 synthetic transcripts. Each run starts a new process. The same process handles all 24 commands with the static prefix retained. No microphone recording, app data or live database changes are involved.

| Model | Threads | Setup incl. prompt | Median | p95 | Peak RSS | Tool | Exact |
|---|---:|---:|---:|---:|---:|---:|---:|
| 0.6B | 2 | 8183 ms | 1018 ms | 1730 ms | 583 MiB | 17/24 | 13/24 |
| 0.6B | 3 | 5467 ms | 897 ms | 1536 ms | 583 MiB | 17/24 | 13/24 |
| 0.6B | 4 | 5291 ms | 814 ms | 1548 ms | 584 MiB | 17/24 | 13/24 |
| 1.7B | 2 | 19637 ms | 2002 ms | 2894 ms | 1288 MiB | 20/24 | 17/24 |
| 1.7B | 3 | 14945 ms | 1725 ms | 2389 ms | 1288 MiB | 20/24 | 17/24 |
| 1.7B | 4 | 10413 ms | 1884 ms | 3047 ms | 1290 MiB | 20/24 | 17/24 |
| 1.7B cached | 4 | 577 ms | 1490 ms | 2282 ms | 1249 MiB | 20/24 | 17/24 |

The first exploratory prompt missed negation. Following prompt and grammar revisions, both models still returned only the first action on one compound request. The table uses the revised planner. Exact matches require the correct tool and both argument fields, ignoring case. These are small single runs, with no controlled thermal or OS page-cache state. RSS includes mapped model pages and excludes the full app and Whisper. Setup is separate from per-command inference. The cache contains only the fixed system instructions, prepared before receiving user input. First import may take longer.

Selection favors exact requests. Four threads had the shortest uncached setup, three had the lowest uncached median for the larger model. Only four threads were retested with the persistent cache. A separate Android JNI run on 12 unseen cases returned 11 correct tools and 10 exact plans. Median was 1576 ms, p95 was 2722 ms and setup was 587 ms. Memory was not sampled in this JNI run. Both missed cases were added to the harness rejection tests. This is below the 95% accuracy goal for autonomous actions.

## Files and reproduction

- [Model 0.6B](https://huggingface.co/unsloth/Qwen3-0.6B-GGUF/blob/50968a4468ef4233ed78cd7c3de230dd1d61a56b/Qwen3-0.6B-Q4_K_M.gguf) SHA-256 `ac2d97712095a558e31573f62f466a3f9d93990898b0ec79d7c974c1780d524a`
- [Model 1.7B](https://huggingface.co/unsloth/Qwen3-1.7B-GGUF/blob/d7f544eead698dbd1f15126ef60b45a1e1933222/Qwen3-1.7B-Q4_K_M.gguf) SHA-256 `b139949c5bd74937ad8ed8c8cf3d9ffb1e99c866c823204dc42c0d91fa181897`
- [llama.cpp](https://github.com/ggml-org/llama.cpp/tree/a7a98e0fffed794396b3fbad4dcdbbc184963645) revision b6500. The script uses Windows, CMake, Ninja, Git and NDK r28c. Set ANDROID_NDK_HOME or use .work/android-ndk-r28c. The native library targets ARMv8.2 with dot product. Run from the project root.

```powershell
./native/build.ps1
./gradlew.bat -Parm64Only -PlocalAgent :app:packagePersonal :app:testDebugUnitTest :app:lintDebug :app:lintVitalPersonal
python native/score.py cases.txt native/results/trial4-0.6.txt native/results/trial4-1.7.txt native/results/cached.txt
python native/score.py holdout.txt native/results/holdout.txt
```

The benchmark executable in .work/sayit-bench takes a GGUF path and thread count. Run it in a private temporary directory on an authorized ARM64 Android phone, feeding the first pipe-delimited field of cases.txt on stdin, one line per command. The first run creates a prefix file beside the model. Use separate directories for uncached runs. Output after the load line is tab-separated latency in ms, peak KiB (0 if unavailable), and the JSON tool request. NativePlanner.java is an isolated JNI smoke test with the same signatures as the app.

## Trying the alpha

Import the verified 1.7B file using Settings → Offline assistant → Import model. The picker copies it to private storage and checks size and SHA-256. Budget about 1.15 GB of app data in addition to the source file. Turning off the assistant preserves the file. Remove model deletes the private copy and cache. A build without -PlocalAgent skips the native library and keeps standard voice commands.

Try “Mark buy groceries as done”, “Rename the folder Ideas to Inspiration” or “Find my notes about Android”. Only unlocked sessions enter the planner. Search displays up to three entry titles. Exact unique names are required for updates. Repeating tasks, deletions, new screenshot permissions and arbitrary multi-step operations are outside the planner. The full installed app, file-picker import, live microphone, battery and thermal behavior still require device validation.
