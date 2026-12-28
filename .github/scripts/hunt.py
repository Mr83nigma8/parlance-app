"""Temporary: leaves out one kind of test, to see which one the lost tap depends on."""
import re, sys
path, kind = sys.argv[1:]
text = open(path).read()
head, *tests = re.split(r"(?m)^(?=    (?:/\*\*[^\n]*\*/\n    )?@Test\n)", text)
tail = tests[-1]
kept = []
for test in tests[:-1]:
    screens = "show(" in test
    if screens != (kind == "screens"):
        kept.append(test)
open(path, "w").write(head + "".join(kept) + tail)
print("kept", len(kept), "of", len(tests))
