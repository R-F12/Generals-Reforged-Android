#!/usr/bin/env python3
"""Imports the labels of a GeneralsX language pack this master does not carry.

The packs live at https://github.com/MYSOREZ/GeneralsZH-Android-Port/tree/main/languages, one
folder per language, `generalszh.str` for Zero Hour.  They are hand translations of the retail
CSF; our masters come from the fork's own dump, so the two overlap without containing one another.

Rules that keep the import safe:
  * our text wins where both have the label - ours is measured against the controls it is drawn in
    and its printf directives are checked;
  * a pack label is taken only when the game would show it: no GX: (the port's own controls), no
    NUMBER:/LETTER: (the dump excludes the single-character tables in every language), nothing EA
    disabled with a leading '*' in the string;
  * nothing carrying '%' comes in unverified: a directive the English lacks reads the wrong
    argument inside UnicodeString::format;
  * --skip leaves out a label whose pack text is longer than the control it is drawn in, which
    `gametext.py labels` names (the lobby's army label holds 15 characters, and the GLA's full
    name is 19).

    python import_language_pack.py <master.str> <pack.str> <language> <where it came from>
                                   [--skip LABEL ...]
    python import_language_pack.py selfcheck

selfcheck drives the rules on synthetic files; CTest runs it as language_pack_import.
"""
import pathlib
import sys
import tempfile


def entries(path):
    lines = pathlib.Path(path).read_text(encoding="utf-8").splitlines()
    out, order, i = {}, [], 0
    while i < len(lines):
        label = lines[i].strip()
        if label and not label.startswith("//") and not label.startswith('"') and label != "END":
            j = i + 1
            while j < len(lines) and not lines[j].strip():
                j += 1
            if j < len(lines) and lines[j].strip().startswith('"'):
                out[label] = lines[j].strip()
                order.append(label)
            i = j
        i += 1
    return out, order


def take(master, pack, skip):
    ours, _ = entries(master)
    theirs, order = entries(pack)
    taken = []
    skipped = {"present": 0, "port labels": 0, "disabled": 0, "directives": 0, "tables": 0,
               "asked": 0}
    for label in order:
        text = theirs[label]
        if label in ours:
            skipped["present"] += 1
        elif label.startswith("GX:"):
            skipped["port labels"] += 1
        elif label.startswith("NUMBER:") or label.startswith("LETTER:"):
            skipped["tables"] += 1
        elif label in skip:
            skipped["asked"] += 1
        elif text.startswith('"*'):
            skipped["disabled"] += 1
        elif "%" in text:
            skipped["directives"] += 1
        else:
            taken.append((label, text))
    return taken, skipped


def write(master, language, source, taken):
    if not taken:
        return
    body = pathlib.Path(master).read_text(encoding="utf-8").rstrip("\n")
    body += ("\n\n// The labels above are this fork's own.  Below are the ones the %s pack\n"
             "// translates and this master did not carry; its text, its quotes, nothing of ours\n"
             "// touched.  The file it came from is %s.\n") % (language, source)
    body += "\n" + "\n\n".join("%s\n%s\nEND" % (label, text) for label, text in taken)
    pathlib.Path(master).write_text(body + "\n", encoding="utf-8")


def selfcheck():
    ours = """// a master
GUI:GameOptions
"خيارات اللعبة"
END
"""
    pack = """// a pack
GUI:GameOptions
"اللعبة"
END
GUI:New
"جديد"
END
GUI:Wide
"جيش التحرير العالمي"
END
GX:ForceAttack
"هجوم"
END
NUMBER:1
"1"
END
DIALOGEVENT:Off
"*مقطوعة"
END
GUI:Directive
"بقيت %d"
END
"""
    checks = 0
    failed = 0

    def claim(ok, what):
        nonlocal checks, failed
        checks += 1
        if not ok:
            failed += 1
            print("FAIL: %s" % what)

    with tempfile.TemporaryDirectory() as tmp:
        master = pathlib.Path(tmp) / "Generals.str"
        master.write_text(ours, encoding="utf-8")
        source = pathlib.Path(tmp) / "generalszh.str"
        source.write_text(pack, encoding="utf-8")

        taken, skipped = take(master, source, {"GUI:Wide"})
        labels = [label for label, _ in taken]
        claim(labels == ["GUI:New"], "only the pack's own live label comes in: %s" % labels)
        claim(skipped["present"] == 1, "our text wins where both have the label")
        claim(skipped["port labels"] == 1, "a GX: label is the port's own")
        claim(skipped["tables"] == 1, "NUMBER:/LETTER: stay out")
        claim(skipped["disabled"] == 1, "an EA-disabled string stays out")
        claim(skipped["directives"] == 1, "an unverified % directive stays out")
        claim(skipped["asked"] == 1, "--skip leaves the label named")

        write(master, "arabic", "a pack", taken)
        merged, _ = entries(master)
        claim(merged["GUI:GameOptions"] == '"خيارات اللعبة"', "the master's own line survives")
        claim(merged["GUI:New"] == '"جديد"', "the imported line parses back")
        claim(len(merged) == 2, "nothing else was written")
        claim("// The labels above are this fork's own." in master.read_text(encoding="utf-8"),
              "the appended block says where it came from")

        before = master.read_text(encoding="utf-8")
        again, _ = take(master, source, {"GUI:Wide"})
        claim(not again, "a second import of the same pack adds nothing")
        write(master, "arabic", "a pack", again)
        claim(master.read_text(encoding="utf-8") == before,
              "and leaves the file as it was")

    print("language pack import: %d checks, %d failed" % (checks, failed))
    return 1 if failed else 0


def main():
    args = sys.argv[1:]
    if args[:1] == ["selfcheck"]:
        return selfcheck()
    skip = set()
    if "--skip" in args:
        at = args.index("--skip")
        skip = set(args[at + 1:])
        args = args[:at]
    if len(args) != 4:
        print(__doc__)
        return 2
    master, pack, language, source = args
    taken, skipped = take(master, pack, skip)
    write(master, language, source, taken)
    print("imported %d labels from %s" % (len(taken), pack))
    print("left out: %s" % ", ".join("%s %d" % kv for kv in skipped.items() if kv[1]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
