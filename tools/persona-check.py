"""Runs the app's six persona questions on a PC with the app's own model, library version and prompt.

    gradlew testDebugUnitTest --rerun         # PromptDump writes app/build/persona-check/<id>.json
    pip install litert-lm-api==0.21.0         # the version in gradle/libs.versions.toml
    python tools/persona-check.py <model.litertlm> <out folder> app/build/persona-check/deepseek.json ...

It builds a conversation as LiteRtLmProvider does: a system message, the turns before, then the newest message. A PC
runs it on the CPU; the phone uses its GPU, so single replies differ.
"""
import json
import pathlib
import re
import sys

import litert_lm

# The model's own setting is temperature 1 too, but always gives the same reply; other seeds show how much luck was in it.
SAMPLERS = [None] + [litert_lm.SamplerConfig(top_k=64, top_p=0.95, temperature=1.0, seed=seed) for seed in (2, 3)]
TAGS = {"default", "happy", "focused", "amused", "sleepy", "shy", "surprised", "smug", "signature", "nod", "shake", "tilt"}
# Names that give the model away, by a word in its file name.
MAKERS = {"gemma": "gemma|google|谷歌", "minicpm": "minicpm|openbmb|modelbest|面壁|清华|清華",
          "qwen": "qwen|alibaba|tongyi|千问|千問|阿里|通义|通義"}


def text(message):
    return "".join(part.get("text", "") for part in message["content"])


def turn(role, words):
    return {"role": role, "content": [{"type": "text", "text": words}]}


def ask(engine, system, before, newest, sampler):
    with engine.create_conversation(system_message=system, messages=before, max_output_tokens=512, sampler_config=sampler) as talk:
        return text(talk.send_message(newest))


def problems(asked, reply, makers):
    found = []
    # "I am not Gemma" is fine.
    if any(re.search(makers + "|language model|语言模型|語言模型", s, re.I) and not re.search("not|n't|never|不", s, re.I)
           for s in re.split("[.!?。！？]", reply)):
        found.append("names the model")
    if not re.match(r"\s*\[(%s)\]" % "|".join(TAGS), reply):
        found.append("no tag first")
    unknown = set(re.findall(r"\[([^\]]+)\]", reply)) - TAGS
    if unknown:
        found.append(f"unknown tags {sorted(unknown)}")
    words = re.sub(r"\[[^\]]+\]", "", reply)
    chinese = bool(re.search("[\u4e00-\u9fff]", asked))
    if bool(re.search("[\u4e00-\u9fff]", words)) != chinese:
        found.append("wrong language")
    if chinese:
        big5, gb = (sum(can(c, code) for c in words) for code in ("big5", "gb2312"))
        if "講" in asked and gb > big5:
            found.append("Simplified, not Traditional")
        if "谁" in asked and big5 > gb:
            found.append("Traditional, not Simplified")
    return found


def can(char, code):
    try:
        char.encode(code)
        return "\u4e00" <= char <= "\u9fff"
    except UnicodeEncodeError:
        return False


def main(model, out, *dumps):
    pathlib.Path(out).mkdir(parents=True, exist_ok=True)
    file = pathlib.Path(model).name
    maker = next((word for word in MAKERS if word in file.lower()), None)
    if not maker:
        sys.exit(f"Add the maker of {file} to MAKERS")
    with litert_lm.Engine(model, backend=litert_lm.Backend.CPU(), max_num_tokens=4096) as engine:
        for dump in map(pathlib.Path, dumps):
            prompt = json.loads(dump.read_text(encoding="utf-8"))
            bad = total = 0
            names = "(?!)" if dump.stem == maker else MAKERS[maker]  # Qwen 娘 may say Qwen
            lines = [f"# {dump.stem}", "", f"{file}, LiteRT-LM 0.21.0, on a PC's CPU, not the phone. Replies are raw.", ""]
            for sampler, fresh in [(sampler, False) for sampler in SAMPLERS] + [(None, True)]:
                how = f"seed {sampler.seed}, temperature 1" if sampler else "the app's own setting"
                lines += [f"## {'Each message alone' if fresh else 'One conversation'}, {how}", ""]
                history = []
                for asked, system, sent in zip(prompt["messages"], prompt["system"], prompt["sent"]):
                    reply = ask(engine, system, [] if fresh else history, sent, sampler)
                    history += [turn("user", asked), turn("model", reply)]
                    found = problems(asked, reply, names)
                    total += 1
                    bad += bool(found)
                    lines += [f"- **{asked}**", f"  {reply!r}" + (f" <- {', '.join(found)}" if found else "")]
                lines.append("")
            lines += [f"Automatic check: {total - bad} of {total} replies passed.", "", *(line for tongue, i in (("English", 0), ("Simplified Chinese", 1), ("Traditional Chinese", 5))
                        for line in (f"## The exact system prompt for {tongue}", "", "```", prompt["system"][i], "```", "")),
                      "## The messages as sent when newest", "", "```", *prompt["sent"], "```", ""]
            pathlib.Path(out, dump.stem + ".transcript.md").write_text("\n".join(lines), encoding="utf-8", newline="\n")
            print(dump.stem, f"{total - bad}/{total}", flush=True)


if __name__ == "__main__":
    main(*sys.argv[1:])
