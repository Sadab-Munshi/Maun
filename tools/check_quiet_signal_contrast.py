#!/usr/bin/env python3
"""Check WCAG 2.x normal-text contrast for Quiet Signal semantic foregrounds."""

from __future__ import annotations


def luminance(hex_color: str) -> float:
    values = [int(hex_color[i : i + 2], 16) / 255 for i in (1, 3, 5)]
    linear = [v / 12.92 if v <= 0.04045 else ((v + 0.055) / 1.055) ** 2.4 for v in values]
    return sum(c * w for c, w in zip(linear, (0.2126, 0.7152, 0.0722)))


def contrast(foreground: str, background: str) -> float:
    high, low = sorted((luminance(foreground), luminance(background)), reverse=True)
    return (high + 0.05) / (low + 0.05)


PAIRS = {
    "light primary text / canvas": ("#17211B", "#F7F6F1"),
    "light secondary text / surface": ("#5F6B63", "#FFFFFF"),
    "light tertiary text / surface (adjusted)": ("#6B756D", "#FFFFFF"),
    "light brand / surface": ("#2E7058", "#FFFFFF"),
    "light success / surface": ("#216B4F", "#FFFFFF"),
    "light warning / surface": ("#8A5600", "#FFFFFF"),
    "light danger / surface": ("#B3261E", "#FFFFFF"),
    "dark primary text / surface": ("#F0F5F1", "#151E18"),
    "dark secondary text / surface": ("#B3C0B7", "#151E18"),
    "dark tertiary text / surface": ("#8F9C93", "#151E18"),
    "dark brand / surface": ("#83C9A7", "#151E18"),
    "dark success / surface": ("#8AD2AE", "#151E18"),
    "dark warning / surface": ("#F3C66D", "#151E18"),
    "dark danger / surface": ("#FFB4AB", "#151E18"),
}


if __name__ == "__main__":
    failed = False
    for name, (foreground, background) in PAIRS.items():
        ratio = contrast(foreground, background)
        passed = ratio >= 4.5
        print(f"{'PASS' if passed else 'FAIL'} {ratio:.2f}:1  {name}")
        failed |= not passed
    raise SystemExit(1 if failed else 0)
