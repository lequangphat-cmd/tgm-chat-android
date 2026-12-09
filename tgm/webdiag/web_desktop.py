#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Screenshots of the TGM Chat web as a desktop browser shows it (no app scripts):
Tin nhắn, Tệp tin and Danh bạ with the sidebar, logged in with the test account.

Env: TGM_TEST_USER, TGM_TEST_APP_PASSWORD, TGM_SERVER, TGM_OUT (default web-desktop).
"""
import base64
import os

from playwright.sync_api import sync_playwright

SERVER = os.environ.get("TGM_SERVER", "https://chat.tgmdental.net").rstrip("/")
USER = os.environ["TGM_TEST_USER"].strip()
PASSWORD = os.environ["TGM_TEST_APP_PASSWORD"].strip()
OUT = os.environ.get("TGM_OUT", "web-desktop")

PAGES = [("tin-nhan", "/apps/spreed/"), ("tep-tin", "/apps/files/"), ("danh-ba", "/apps/contacts/")]


def main():
    os.makedirs(OUT, exist_ok=True)
    with sync_playwright() as p:
        browser = p.chromium.launch()
        ctx = browser.new_context(viewport={"width": 1440, "height": 900}, device_scale_factor=2,
                                  locale="vi-VN", timezone_id="Asia/Ho_Chi_Minh")
        page = ctx.new_page()
        auth = base64.b64encode(f"{USER}:{PASSWORD}".encode()).decode()
        page.set_extra_http_headers({"Authorization": "Basic " + auth})
        for name, path in PAGES:
            page.goto(SERVER + path, wait_until="domcontentloaded", timeout=90000)
            page.wait_for_timeout(8000)
            page.screenshot(path=f"{OUT}/{name}.png")
            print("screenshot", name, page.url)
        browser.close()


if __name__ == "__main__":
    main()
