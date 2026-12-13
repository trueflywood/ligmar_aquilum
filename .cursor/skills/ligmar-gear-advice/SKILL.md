---
name: ligmar-gear-advice
description: Ligmar Advisor gear recommendation rules and tests. Use when changing GearAdvisor, verdicts (GIVE/EQUIP/KEEP/SELL/DISASSEMBLE/STASH), class filters, or GearAdvisorTest for ligmar_aquilum.
---

# Ligmar Advisor: gear advice

Repo: `trueflywood/ligmar_aquilum`. Push to `main`; no PR unless asked.

Advice is covered by unit tests on a ready `ParsedItem` (`GearAdvisorTest`), not by screenshot OCR fixtures. OCR/parse bugs use skill `ligmar-ocr-release`.

## When new rules contradict old tests

If a new recommendation requirement **contradicts** existing advice (old `GearAdvisorTest` / verdict cases fail, or two owner requests disagree): **stop and ask** how the advisor should behave.

Do not silently rewrite old tests to match the new request, and do not ignore the new request to keep old tests green. Wait for an explicit choice, then update tests and code together.
