from pathlib import Path
import sys

source = Path(sys.argv[1])
files = ["quickjs.c", "quickjs.h", "quickjs-c-atomics.h", "libunicode.c", "libregexp.c",
         "dtoa.c", "list.h", "qjsc.c", "quickjs-libc.c"]
holders = {
    line.removeprefix(" * ")
    for name in files
    for line in (source / name).read_text().split("*/", 1)[0].splitlines()
    if line.startswith(" * Copyright")
}
print((source / "LICENSE").read_text())
print(*sorted(holders), sep="\n")
tables = (source / "libunicode-table.h").read_text()
start = tables.index("UNICODE LICENSE V3")
print(tables[start:tables.index("*/", start)].strip())
