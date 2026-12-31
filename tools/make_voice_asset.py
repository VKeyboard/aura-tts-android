#!/usr/bin/env python3
"""Turn a phonon voice .safetensors (speaker_wavs, 1 x 512 x steps) into an Aura bundled voice folder."""
import json, struct, hashlib, os, sys

WIDTH = 512

def frames_of(path):
    b = open(path, 'rb').read()
    n = struct.unpack('<Q', b[:8])[0]
    h = json.loads(b[8:8+n])
    t = h['speaker_wavs']
    shape = t['shape']
    axis = 1 if len(shape) == 3 and shape[0] == 1 else 0
    steps = shape[axis+1]
    assert shape[axis] == WIDTH, shape
    start = 8 + n + t['data_offsets'][0]
    data = b[start:start + 4*WIDTH*steps]
    vals = struct.unpack('<%df' % (WIDTH*steps), data)
    frames = [0.0]*(WIDTH*steps)
    for c in range(WIDTH):
        for s in range(steps):
            frames[s*WIDTH + c] = vals[c*steps + s]
    return frames, steps

def key_of(frames):
    packed = struct.pack('<%df' % len(frames), *frames)
    return hashlib.sha256(packed).hexdigest()[:16]

def install(src, name, gender, lang, out_root):
    frames, steps = frames_of(src)
    key = key_of(frames)
    d = os.path.join(out_root, key)
    os.makedirs(d, exist_ok=True)
    open(os.path.join(d, 'voice.safetensors'), 'wb').write(open(src, 'rb').read())
    info = {"type": "fasih-phonon-voice", "format": 1, "id": key, "engine": "Phonon",
            "name": name, "gender": gender, "languages": [lang], "levels": {}, "formerNames": []}
    json.dump(info, open(os.path.join(d, 'voice.json'), 'w'), ensure_ascii=False, indent=1)
    print(key, name, steps, 'steps ->', d)

if __name__ == '__main__':
    src, name, gender, lang, out = sys.argv[1:6]
    install(src, name, gender, lang, out)
