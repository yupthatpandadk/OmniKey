"""
Builds OmniKey's word lists (word<TAB>frequency 1-255).

Sources:
- tools/data/en_50k.txt, da_50k.txt + the larger *_full.txt lists from
  FrequencyWords by Hermit Dave (https://github.com/hermitdave/FrequencyWords),
  content licensed CC BY-SA 4.0. Pass the folder with the full lists as argv[1].
- English spelling coverage from the system Hunspell dictionary (en_US.dic).

Run from the repo root:  python3 tools/gen_words.py [/path/to/FrequencyWords/content/2018]
"""
import math, os, re, shutil, sys

LIMIT = {"en": 90000, "da": 90000}
MIN_COUNT = 4
src = sys.argv[1] if len(sys.argv) > 1 else None

def load_counts(lang):
    full = os.path.join(src, lang, f"{lang}_full.txt") if src else None
    path = full if full and os.path.exists(full) else f"tools/data/{lang}_50k.txt"
    letters = r"a-zà-öø-ÿæøå" if lang == "da" else r"a-z"
    ok = re.compile(rf"^[{letters}]+(?:'[a-z]+)?$")
    out = {}
    for line in open(path, encoding="utf-8"):
        parts = line.split()
        if len(parts) != 2: continue
        w, c = parts[0].lower(), int(parts[1])
        if c < MIN_COUNT: break
        if not ok.match(w) or len(w) > 20: continue
        if len(w) == 1 and w not in ("a", "i", "å", "ø", "o"): continue
        out[w] = out.get(w, 0) + c
        if len(out) >= LIMIT[lang]: break
    return out

def scale(counts):
    hi = math.log(max(counts.values())); lo = math.log(MIN_COUNT)
    return {w: max(1, min(255, round(10 + 245 * (math.log(c) - lo) / (hi - lo)))) for w, c in counts.items()}

def hunspell_words():
    words = set()
    p = "/usr/share/hunspell/en_US.dic"
    if not os.path.exists(p): return words
    for l in open(p, encoding="latin-1").read().split("\n")[1:]:
        w = l.split("/")[0].strip()
        if w.isalpha() and w.islower() and 1 < len(w) < 17: words.add(w)
    return words

for lang in ("en", "da"):
    freq = scale(load_counts(lang))
    if lang == "en":
        for w in hunspell_words():
            freq.setdefault(w, 3)  # real words that subtitles rarely use
    if lang == "en":
        # The subtitle lists split contractions ("don", "t"), so add them back, ranked like their base word
        contractions = ("don't doesn't didn't isn't aren't wasn't weren't haven't hasn't hadn't won't wouldn't can't couldn't "
                        "shouldn't mustn't needn't i'm i've i'll i'd you're you've you'll you'd he's he'll he'd she's she'll she'd "
                        "it's it'll we're we've we'll we'd they're they've they'll they'd that's that'll what's where's who's how's "
                        "there's here's let's y'all ain't").split()
        for c in contractions:
            base = c.split("'")[0]
            freq[c] = max(freq.get(c, 0), min(250, freq.get(base, 150) + 10))
            plain = c.replace("'", "")
            # Drop apostrophe-less twins that aren't real words, so "dont" gets fixed to "don't"
            if plain not in ("cant", "wont", "well", "were", "its", "hell", "shed", "shell", "id", "ill", "wed", "lets", "hes", "shes", "whos", "heres"):
                freq.pop(plain, None)
    for one in (["a", "i"] if lang == "en" else ["i", "å", "ø"]):
        freq[one] = max(freq.get(one, 0), 200)
    data = "".join(f"{w}\t{c}\n" for w, c in sorted(freq.items(), key=lambda kv: -kv[1]))
    for out in (f"android/app/src/main/assets/words_{lang}.txt", f"ios/Keyboard/Resources/words_{lang}.txt"):
        open(out, "w", encoding="utf-8").write(data)
    print(lang, len(freq), "words")
