#!/usr/bin/env python3
"""Вспомогательные шаги CI: решение о релизе, итоги тестов, счётчики фикстур, описание релиза.

Версию скрипт только читает из app/build.gradle.kts. Секреты подписи сюда не передаются.
"""

import argparse
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

GRADLE_FILE = "app/build.gradle.kts"
FIXTURES = Path("app/src/test/resources/screenshots/items")
TEST_SOURCES = Path("app/src/test")
TEST_RESULTS = Path("app/build/test-results/testDebugUnitTest")

VERSION_RE = re.compile(r'^\s*versionName\s*=\s*"([^"]+)"', re.M)
CODE_RE = re.compile(r"^\s*versionCode\s*=\s*(\d+)", re.M)
SEMVER_RE = re.compile(r"^(\d+)\.(\d+)\.(\d+)$")
FRAME_RE = re.compile(r"^(full|full_.+|top|bottom)\.jpg$")
TRAILER_RE = re.compile(r"^(Co-authored-by|Signed-off-by|Reviewed-by|Change-Id|Made-with):", re.I)


def fail(message):
    print(f"::error::{message}")
    sys.exit(1)


def run(*cmd, check=True):
    return subprocess.run(cmd, check=check, capture_output=True, text=True, encoding="utf-8")


def git(*args):
    return run("git", *args).stdout


def output(name, value):
    path = os.environ.get("GITHUB_OUTPUT")
    if path:
        with open(path, "a", encoding="utf-8") as f:
            f.write(f"{name}={value}\n")
    else:
        print(f"{name}={value}")


def summary(text):
    print(text)
    path = os.environ.get("GITHUB_STEP_SUMMARY")
    if path:
        with open(path, "a", encoding="utf-8") as f:
            f.write(text + "\n\n")


def parse_version(text):
    match = VERSION_RE.search(text)
    return match.group(1) if match else None


def parse_code(text):
    match = CODE_RE.search(text)
    return int(match.group(1)) if match else None


def semver(version):
    match = SEMVER_RE.match(version or "")
    return tuple(int(part) for part in match.groups()) if match else None


def gradle_at(ref):
    result = run("git", "show", f"{ref}:{GRADLE_FILE}", check=False)
    return result.stdout if result.returncode == 0 else ""


def commit_exists(ref):
    return run("git", "cat-file", "-e", f"{ref}^{{commit}}", check=False).returncode == 0


def api_exists(repo, path):
    """True при 200, False при 404; любая другая ошибка останавливает прогон."""
    result = run("gh", "api", "--silent", f"repos/{repo}/{path}", check=False)
    if result.returncode == 0:
        return True
    if "HTTP 404" in result.stderr or "HTTP 404" in result.stdout:
        return False
    fail(f"Не удалось проверить {path}: {result.stderr.strip()}")


def release_exists(repo, tag):
    return api_exists(repo, f"git/ref/tags/{tag}") or api_exists(repo, f"releases/tags/{tag}")


def resolve_base(before, head):
    if before and set(before) != {"0"}:
        if commit_exists(before):
            return before
        run("git", "fetch", "--no-tags", "origin", before, check=False)
        if commit_exists(before):
            return before
    if commit_exists(f"{head}^"):
        return git("rev-parse", f"{head}^").strip()
    return None


def find_bump_commit(base, head, version):
    """Самый ранний коммит диапазона, в котором появилась эта версия."""
    commits = git("rev-list", "--reverse", "--topo-order", f"{base}..{head}", "--", GRADLE_FILE).split()
    for sha in commits:
        if parse_version(gradle_at(sha)) == version:
            return sha
    return git("rev-parse", head).strip()


def skip(message):
    summary(message)
    output("release", "false")


def cmd_detect(args):
    head = args.head
    current_text = gradle_at(head)
    current = parse_version(current_text)
    if not semver(current):
        fail(f"В {GRADLE_FILE} нет versionName вида X.Y.Z (найдено: {current}).")

    base = resolve_base(args.before, head)
    if not base:
        skip("Релиз не нужен: нет предыдущего коммита для сравнения версии.")
        return
    previous_text = gradle_at(base)
    previous = parse_version(previous_text)
    if not semver(previous):
        skip(f"Релиз не нужен: в предыдущем коммите нет versionName вида X.Y.Z (найдено: {previous}).")
        return

    if semver(current) <= semver(previous):
        skip(f"Релиз не нужен: versionName не поднята ({previous} → {current}).")
        return

    tag = f"v{current}"
    if release_exists(args.repo, tag):
        skip(f"Релиз не нужен: {tag} уже существует.")
        return

    old_code, new_code = parse_code(previous_text), parse_code(current_text)
    if old_code is not None and new_code is not None and new_code <= old_code:
        print(f"::warning::versionName поднята, а versionCode нет ({old_code} → {new_code}).")

    summary(f"versionName поднята: {previous} → {current}. После тестов будет выпущен {tag}.")
    output("release", "true")
    output("version", current)
    output("previous", previous)
    output("bump_commit", find_bump_commit(base, head, current))


def cmd_check_absent(args):
    tag = f"v{args.version}"
    if release_exists(args.repo, tag):
        if args.strict:
            fail(f"{tag} появился во время сборки, повторный выпуск остановлен.")
        summary(f"{tag} уже существует, повторный выпуск пропущен.")
        output("absent", "false")
    else:
        output("absent", "true")


def count_fixtures():
    if not FIXTURES.is_dir():
        fail(f"Нет каталога фикстур {FIXTURES}.")
    variants = sum(1 for p in FIXTURES.rglob("expected.json") if p.is_file())
    frames = sum(1 for p in FIXTURES.rglob("*") if p.is_file() and FRAME_RE.match(p.name))
    if not variants or not frames:
        fail(f"Фикстуры не найдены: вариантов {variants}, кадров {frames}.")
    return variants, frames


def plural(n, one, few, many):
    if n % 10 == 1 and n % 100 != 11:
        return one
    if 2 <= n % 10 <= 4 and not 12 <= n % 100 <= 14:
        return few
    return many


def fixtures_line(variants, frames):
    v = plural(variants, "папка", "папки", "папок")
    f = plural(frames, "кадр", "кадра", "кадров")
    return f"Фикстуры: {variants} {v} вариантов, {frames} {f} распознавания."


def fixture_test_classes():
    """Классы тестов, которые проходят по всем вариантам фикстур."""
    classes = []
    for source in TEST_SOURCES.rglob("*.kt"):
        text = source.read_text(encoding="utf-8")
        if "FixtureImages.listVariantDirs()" not in text or "@Test" not in text:
            continue
        package = re.search(r"^package\s+([\w.]+)", text, re.M)
        prefix = package.group(1) + "." if package else ""
        classes.append(prefix + source.stem)
    return sorted(classes)


def cmd_tests(args):
    suites = {}
    for path in TEST_RESULTS.glob("TEST-*.xml"):
        root = ET.parse(path).getroot()
        suites[root.get("name")] = {k: int(root.get(k, 0)) for k in ("tests", "failures", "errors", "skipped")}
    if not suites:
        fail("Результаты unit-тестов не найдены.")

    total = sum(s["tests"] for s in suites.values())
    failed = sum(s["failures"] + s["errors"] for s in suites.values())
    skipped = sum(s["skipped"] for s in suites.values())
    variants, frames = count_fixtures()

    classes = fixture_test_classes()
    missing = [c for c in classes if c not in suites or suites[c]["tests"] - suites[c]["skipped"] <= 0]
    fixture_tests = sum(suites[c]["tests"] for c in classes if c in suites)

    summary(
        f"Unit-тесты: всего {total}, упало {failed}, пропущено {skipped}.\n\n"
        f"Тестов по всем screenshot-фикстурам: {fixture_tests} в {len(classes) - len(missing)} классах.\n\n"
        + fixtures_line(variants, frames)
    )
    if failed:
        fail(f"Упало тестов: {failed}.")
    if not classes:
        fail("Не найдены тесты, которые проходят по всем screenshot-фикстурам.")
    if missing:
        fail("Не выполнены тесты screenshot-фикстур: " + ", ".join(missing))
    output("tests", total - skipped)


def sentence(text):
    text = text.strip()
    if not text:
        return text
    text = text[0].upper() + text[1:]
    return text if text[-1] in ".!?…" else text + "."


def readme_entry(version):
    path = Path("README.md")
    if not path.exists():
        return ""
    pattern = re.compile(rf"^[-*]\s+\*\*v?{re.escape(version)}\*\*\s*[—–:-]\s*(.+)$", re.M)
    match = pattern.search(path.read_text(encoding="utf-8"))
    return sentence(match.group(1)) if match else ""


def plan_entry(version):
    path = Path("docs/DEVELOPMENT_PLAN.md")
    if not path.exists():
        return ""
    pattern = re.compile(rf"^\|[^|]*\|[^|]*\|\s*v{re.escape(version)}:\s*(.+?)\s*\|\s*$", re.M)
    matches = pattern.findall(path.read_text(encoding="utf-8"))
    return sentence(matches[-1]) if matches else ""


def clean_subject(subject, version):
    subject = re.sub(r"^\w+(\([^)]*\))?!?:\s*", "", subject)
    subject = re.sub(rf"\s*\(?v?{re.escape(version)}\)?\s*:?\s*", " ", subject)
    return sentence(subject)


def clean_body(body):
    lines = [line for line in body.splitlines() if not TRAILER_RE.match(line.strip())]
    return "\n".join(lines).strip()


def changes_text(version, commit):
    subject = git("log", "-1", "--format=%s", commit).strip()
    body = clean_body(git("log", "-1", "--format=%b", commit))
    if not body:
        lead = readme_entry(version) or plan_entry(version) or clean_subject(subject, version)
        return lead or f"Ligmar Advisor {version}."
    lead = clean_subject(subject, version)
    if lead and re.match(r"^([-*•]|\d+[.)])\s", body):
        return f"{lead}\n\n{body}"
    return body


def previous_has_same_cert(repo, previous, cert):
    result = run("gh", "api", f"repos/{repo}/releases/tags/v{previous}", "--jq", ".body // \"\"", check=False)
    return result.returncode == 0 and cert in result.stdout.lower()


def apk_url(repo, version):
    return f"https://github.com/{repo}/releases/download/v{version}/LigmarAdvisor_{version}.apk"


def cmd_notes(args):
    variants, frames = count_fixtures()
    signature = f"Подпись release-ключа SHA-256 {args.cert}"
    if args.previous and previous_has_same_cert(args.repo, args.previous, args.cert):
        signature += f", та же, что у v{args.previous}"
    notes = "\n\n".join([
        changes_text(args.version, args.commit),
        f"APK: {apk_url(args.repo, args.version)}",
        fixtures_line(variants, frames),
        signature + ".",
    ]) + "\n"
    Path(args.out).write_text(notes, encoding="utf-8")
    print(notes)


def main():
    parser = argparse.ArgumentParser()
    sub = parser.add_subparsers(dest="command", required=True)

    p = sub.add_parser("detect")
    p.add_argument("--repo", required=True)
    p.add_argument("--before", default="")
    p.add_argument("--head", default="HEAD")
    p.set_defaults(func=cmd_detect)

    p = sub.add_parser("check-absent")
    p.add_argument("--repo", required=True)
    p.add_argument("--version", required=True)
    p.add_argument("--strict", action="store_true")
    p.set_defaults(func=cmd_check_absent)

    p = sub.add_parser("tests")
    p.set_defaults(func=cmd_tests)

    p = sub.add_parser("notes")
    p.add_argument("--repo", required=True)
    p.add_argument("--version", required=True)
    p.add_argument("--previous", default="")
    p.add_argument("--commit", required=True)
    p.add_argument("--cert", required=True)
    p.add_argument("--out", required=True)
    p.set_defaults(func=cmd_notes)

    args = parser.parse_args()
    args.func(args)


if __name__ == "__main__":
    main()
