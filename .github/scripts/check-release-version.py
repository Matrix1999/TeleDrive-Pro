"""Reject release downgrades and distinguish a new repository from API errors."""
import base64
import json
import os
import re
import urllib.parse
import urllib.request

repo = os.environ["GITHUB_REPOSITORY"]
version = os.environ["VERSION"]
code = int(os.environ["VERSION_CODE"])
token = os.environ["GH_TOKEN"]

def get(path):
    request = urllib.request.Request("https://api.github.com/repos/" + repo + path,
        headers={"Authorization": "Bearer " + token, "Accept": "application/vnd.github+json"})
    with urllib.request.urlopen(request, timeout=20) as response:
        return json.load(response)

def numeric(tag):
    match = re.fullmatch(r"(?:android-)?v?(\d+)\.(\d+)\.(\d+)", tag)
    return tuple(map(int, match.groups())) if match else None

candidate = numeric(version)
if not candidate or code <= 0:
    raise SystemExit("Invalid application version.")
head = get("/git/ref/heads/master")["object"]["sha"]
if head != os.environ["GITHUB_SHA"]:
    raise SystemExit("Refusing to publish an older master commit.")
stable = []
page = 1
while True:
    releases = get(f"/releases?per_page=100&page={page}")
    stable.extend(r for r in releases if not r.get("draft") and not r.get("prerelease"))
    if len(releases) < 100:
        break
    page += 1
for release in stable:
    tag = release.get("tag_name", "")
    previous = numeric(tag)
    if previous is None:
        continue
    if previous > candidate:
        raise SystemExit("Release version would downgrade the existing release.")
    if previous == candidate:
        with open(os.environ["GITHUB_ENV"], "a") as env:
            env.write("RELEASE_SKIP=true\n")
        print("Version already published; immutable assets are unchanged.")
        raise SystemExit(0)
    source = get("/contents/gradle/libs.versions.toml?ref=" + urllib.parse.quote(tag, safe=""))
    catalog = base64.b64decode(source["content"]).decode("utf-8")
    match = re.search(r'^appVersionCode = "(\d+)"$', catalog, re.MULTILINE)
    if not match or int(match.group(1)) >= code:
        raise SystemExit("Version code must be greater than every prior published version code.")
print("Release version is eligible.")
