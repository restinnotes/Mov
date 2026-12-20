"""Optional actual browser test: pip install playwright; set CHROMIUM_PATH when needed."""

import argparse
import functools
import http.server
import os
import threading

from playwright.sync_api import sync_playwright, expect


def run(site):
    class Handler(http.server.SimpleHTTPRequestHandler):
        def log_message(self, *a):
            pass

    server = http.server.ThreadingHTTPServer(
        ("127.0.0.1", 0), functools.partial(Handler, directory=site)
    )
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    checks = 0
    try:
        with sync_playwright() as pw:
            browser = pw.chromium.launch(executable_path=os.environ.get("CHROMIUM_PATH"), headless=True)
            for width in [360, 1280]:
                page = browser.new_page(viewport={"width": width, "height": 800})
                reqs = []
                page.on("request", lambda r: reqs.append(r.url))
                page.goto("http://127.0.0.1:%d/" % server.server_port)
                expect(page.get_by_role("heading", level=1)).to_contain_text("查录音")
                page.get_by_role("button", name="Jeanne Bovet").click()
                expect(page.get_by_role("heading", level=2, name="Jeanne Bovet")).to_be_visible()
                page.get_by_role("button", name="瑪莎·阿格麗希").click()
                expect(page.get_by_role("heading", level=2, name="Martha Argerich")).to_be_visible()
                page.get_by_role("button", name="贝多芬 Op.111").click()
                expect(
                    page.get_by_role("heading", level=2, name="Piano Sonata No. 32", exact=True)
                ).to_be_visible()
                page.get_by_role("button", name="查看录音参照").click()
                expect(page.locator("article li")).to_have_count(2)
                expect(page.locator("article li").first).to_contain_text("1932")
                qs = page.get_by_role("searchbox")
                qs.fill("不存在的名字6789")
                qs.press("Enter")
                expect(page.get_by_role("status")).to_contain_text("没有找到")
                qs.fill("")
                expect(page.locator("article")).to_have_count(0)
                assert page.evaluate("document.documentElement.scrollWidth <= window.innerWidth")
                assert all(url.startswith("http://127.0.0.1:") for url in reqs)
                # Force hard network failure for a cold shard; distinguish error from no results.
                page.route("**/v1/shards/alias/**", lambda route: route.abort())
                qs.fill("Bronisław Huberman")
                qs.press("Enter")
                expect(page.get_by_role("status")).to_contain_text("暂时无法读取")
                page.unroute("**/v1/shards/alias/**")
                qs.press("Enter")
                expect(page.get_by_role("heading", level=2, name="Bronisław Huberman")).to_be_visible()
                page.close()
                checks += 1
            browser.close()
    finally:
        server.shutdown()
        thread.join()
        server.server_close()
    print(
        f"{checks} real Chromium layouts passed: names, Chinese variants, compound work, two reference links, missing name, clear, injected network failure & retry, no external requests"
    )


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("site")
    run(p.parse_args().site)
