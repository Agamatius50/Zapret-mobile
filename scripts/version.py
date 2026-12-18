"""Read the manifest and reject reusing or decreasing a published version."""
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ANDROID = "{http://schemas.android.com/apk/res/android}"
VERSION = re.compile(r"(?:0|[1-9]\d*)(?:\.(?:0|[1-9]\d*)){2}", re.ASCII)


def read_version(xml):
    root = ET.fromstring(xml)
    name = root.attrib[ANDROID + "versionName"]
    code = int(root.attrib[ANDROID + "versionCode"])
    if not VERSION.fullmatch(name) or not 1 <= code <= 2100000000:
        raise ValueError("Expected X.Y.Z and a positive Android versionCode")
    return name, code


def should_publish(current, previous):
    if previous is None:
        return True
    if current == previous:
        return False
    if number(current[0]) <= number(previous[0]) or current[1] <= previous[1]:
        raise ValueError("Increase both versionName and versionCode for a new release")
    return True


def number(name):
    return tuple(map(int, name.split(".")))


def previous_release():
    tags = subprocess.check_output(["git", "tag", "--list", "v*"], text=True).splitlines()
    names = [tag[1:] for tag in tags if VERSION.fullmatch(tag[1:])]
    if not names:
        return None
    latest = max(names, key=number)
    previous = read_version(subprocess.check_output(
        ["git", "show", f"refs/tags/v{latest}:AndroidManifest.xml"]))
    if previous[0] != latest:
        raise ValueError("Release tag does not match its Android manifest")
    return previous


if __name__ == "__main__":
    version = read_version(Path("AndroidManifest.xml").read_bytes())
    if sys.argv[1:] == ["--release"]:
        print("version=" + version[0])
        print("publish=" + str(should_publish(version, previous_release())).lower())
    else:
        print(version[0])
