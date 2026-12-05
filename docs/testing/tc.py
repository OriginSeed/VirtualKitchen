# -*- coding: utf-8 -*-
"""Tiny helper for writing test cases compactly.

steps / expected / pre: separate items with " | " - they become numbered
steps or bullet lines in the sheet.
"""


def tc(feature, name, steps, expected, pri="P2", typ="Functional", plat="Both",
       pre=None, data="", desc=None):
    return {"feature": feature, "name": name, "steps": steps, "expected": expected,
            "pri": pri, "typ": typ, "plat": plat, "pre": pre, "data": data, "desc": desc}
