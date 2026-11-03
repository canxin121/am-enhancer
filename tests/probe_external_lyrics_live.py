#!/usr/bin/env python3
"""Opt-in, read-only anonymous QQ Music response probe. Never prints lyric text."""
import json
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory
from urllib.parse import urlencode
from urllib.request import Request, urlopen

HEADERS = {"User-Agent": "AMEnhancer/0.1 (lyrics-source-validation)", "Accept": "application/json"}


def request(url, data=None):
    headers = dict(HEADERS)
    if data is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(data).encode("utf-8")
    with urlopen(Request(url, data=data, headers=headers), timeout=10) as response:
        if response.status != 200:
            raise RuntimeError(f"Source returned HTTP {response.status}")
        raw = response.read(768 * 1024 + 1)
        if len(raw) > 768 * 1024:
            raise ValueError("Unbounded lyrics payload")
        return json.loads(raw)


def main():
    song = request("https://c.y.qq.com/soso/fcgi-bin/client_search_cp?" +
                   urlencode({"format": "json", "p": 1, "n": 3, "w": "Lemon 米津玄师"}))
    matches = song.get("data", {}).get("song", {}).get("list", [])
    if not matches:
        raise AssertionError("No anonymous search result")
    mid = matches[0]["songmid"]
    request_body = {
        "comm": {"ct": 11, "cv": 13020508},
        "req_1": {"module": "music.musichallSong.PlayLyricInfo",
                  "method": "GetPlayLyricInfo",
                  "param": {"songMID": mid, "songID": 0, "crypt": 1,
                            "qrc": 1, "trans": 1, "roma": 1}},
    }
    response = request("https://u.y.qq.com/cgi-bin/musicu.fcg", request_body)
    block = response.get("req_1", {})
    if block.get("code") != 0:
        raise AssertionError("QQ lyric request rejected")
    data = block.get("data", {})
    with TemporaryDirectory(prefix="qq-lyrics-probe-") as folder:
        files = []
        for key in ("lyric", "trans", "roma"):
            value = data.get(key, "")
            if not value:
                continue
            if len(value) > 700_000:
                raise AssertionError("Oversized encoded lyric track")
            path = Path(folder) / (key + ".hex")
            path.write_text(value, encoding="utf-8")
            files.append(str(path))
        if len(files) < 2:
            raise AssertionError("Not enough annotated tracks in QQ response")
        subprocess.run([
            "java", "-Damenhancer.externalLyrics.disableNetwork=true",
            "-cp", "build/content-lyrics-fixtures/classes",
            "cn.cxits.amenhancer.ContentLanguageExternalLyricsLiveProbe",
            *files,
        ], check=True)
    print("Live QQ Music lyric tracks decoded and counted; lyric text discarded")


if __name__ == "__main__":
    main()
