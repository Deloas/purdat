# -*- coding: utf-8 -*-
"""模拟 WebConfig 的视图转发，对构建回灌产物做本地验证：
/ 与 /index.html -> static/index.html；/runs/* -> static/report.html；
其余按静态文件（/report-assets、/fixtures）。用法：python serve_built.py 8099
"""
import sys
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

STATIC = Path(__file__).resolve().parents[2] / "src" / "main" / "resources" / "static"
PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8099


class ForwardHandler(SimpleHTTPRequestHandler):
    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory=str(STATIC), **kwargs)

    def do_GET(self):  # noqa: N802
        path = self.path.split("?", 1)[0]
        if path.startswith("/runs/"):
            self.path = "/report.html"
        elif path == "/":
            self.path = "/index.html"
        return super().do_GET()

    def log_message(self, fmt, *args):  # 安静输出
        pass


if __name__ == "__main__":
    print(f"serving built static at http://127.0.0.1:{PORT} (root={STATIC})")
    ThreadingHTTPServer(("127.0.0.1", PORT), ForwardHandler).serve_forever()
