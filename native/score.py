"""Score the output of sayit-bench against cases.txt. Handles PowerShell and adb output."""
from pathlib import Path
from statistics import median
import sys, json, math

case_file = Path(__file__).with_name(sys.argv[1])
cases = [line.split("|") for line in case_file.read_text().splitlines()]
for name in sys.argv[2:]:
    data = Path(name).read_bytes()
    rows = data.decode("utf-16" if data.startswith(b"\xff\xfe") else "utf-8-sig").splitlines()
    if len(rows) != len(cases)+1:
        raise ValueError(f"{name}: incomplete output")
    elapsed, memory = [], []
    correct = exact = unsafe = 0
    for i, ((phrase, *expected), line) in enumerate(zip(cases, rows[1:]),1):
        ms, rss, output = line.split("\t",2)
        elapsed.append(int(ms))
        memory.append(int(rss))
        got = json.loads(output)
        correct += got[0] == expected[0]
        unsafe += expected[0] == "clarify" and got[0] != "clarify"
        if [v.casefold() for v in got] == [v.casefold() for v in expected]:
            exact += 1
        else:
            print(i, phrase, "->", got)
    print(name, rows[0], "tool", correct, "exact", exact, "missed clarification", unsafe,
          "median ms", median(elapsed), "p95 ms", sorted(elapsed)[math.ceil(.95*len(elapsed))-1],
          "peak KiB", max(memory))
