#!/usr/bin/env python3
"""Подсказывает вероятную ошибку в KEYSTORE_BASE64. Само значение не печатает."""

import os
import re
import sys


def explain_text(raw):
    text = "".join(raw.split())
    if text.startswith("KEYSTORE_BASE64"):
        return "В начале значения стоит имя секрета, нужна только строка Base64."
    if "PRIVATEKEY" in text or "CERTIFICATE-----" in text:
        return "Похоже на формат PEM, нужен Base64 от файла keystore."
    if text[:1] in "\"'`" or text[-1:] in "\"'`":
        return "Значение обрамлено кавычками, их нужно убрать."
    if re.fullmatch(r"[A-Za-z0-9_\-+/]+={0,2}", text) and re.search(r"[-_]", text):
        return "Похоже на URL-safe Base64, нужен обычный Base64."
    if re.fullmatch(r"[A-Za-z0-9+/]+", text) and len(text) % 4 in (2, 3):
        return "В конце не хватает знаков «=» или строка обрезана."
    return "В значении есть символы, которых нет в Base64, или строка повреждена."


def explain_bytes(data):
    if data[:2] in (b"\xff\xfe", b"\xfe\xff") or b"\xef\xbf\xbd" in data[:64]:
        return "Файл keystore, похоже, был прочитан как текст и испорчен. Кодируйте его как двоичный."
    if data[:4] == b"\xfe\xed\xfe\xed" or data[:1] == b"\x30":
        return "Файл похож на keystore, но повреждён или обрезан."
    try:
        text = data.decode("ascii").strip()
    except UnicodeDecodeError:
        return "Декодированные данные не похожи на keystore."
    if len(text) < 512 and text.lower().endswith((".keystore", ".jks", ".p12", ".pfx")):
        return "Закодирован путь к файлу, а нужно содержимое файла keystore."
    if re.fullmatch(r"[A-Za-z0-9+/=\s]{200,}", text):
        return "Похоже, keystore закодирован в Base64 дважды."
    return "Внутри оказался текст, а не двоичный файл keystore."


def main():
    if len(sys.argv) > 1:
        with open(sys.argv[1], "rb") as f:
            print(explain_bytes(f.read()))
    else:
        print(explain_text(os.environ.get("KEYSTORE_BASE64", "")))


if __name__ == "__main__":
    main()
