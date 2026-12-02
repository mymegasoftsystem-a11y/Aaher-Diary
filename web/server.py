#!/usr/bin/env python3
"""Aaher Diary - simple web diary (description + amount), Python stdlib only."""
import csv, hashlib, io, json, os, sqlite3, time
from http.server import ThreadingHTTPServer, BaseHTTPRequestHandler
from http.cookies import SimpleCookie

BASE = os.path.dirname(os.path.abspath(__file__))
DB = os.path.join(BASE, "aaher.db")
PORT = int(os.environ.get("AAHER_PORT", "5002"))
PIN = os.environ.get("AAHER_PIN", "1234")
TOKEN = hashlib.sha256(("aaher-diary:" + PIN).encode()).hexdigest()


def db():
    c = sqlite3.connect(DB)
    c.row_factory = sqlite3.Row
    return c


with db() as c:
    c.execute("""CREATE TABLE IF NOT EXISTS entries(
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        description TEXT NOT NULL,
        amount REAL NOT NULL,
        checked INTEGER NOT NULL DEFAULT 0,
        created INTEGER NOT NULL)""")


class H(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def send(self, code, body=b"", ctype="application/json; charset=utf-8", extra=None):
        if isinstance(body, (dict, list)):
            body = json.dumps(body, ensure_ascii=False).encode()
        elif isinstance(body, str):
            body = body.encode()
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        for k, v in (extra or {}).items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(body)

    def authed(self):
        ck = SimpleCookie(self.headers.get("Cookie", ""))
        return "ad" in ck and ck["ad"].value == TOKEN

    def body(self):
        n = int(self.headers.get("Content-Length") or 0)
        try:
            return json.loads(self.rfile.read(n) or b"{}")
        except Exception:
            return {}

    @staticmethod
    def clean(d):
        desc = str(d.get("description", "")).strip()[:500]
        try:
            amt = float(str(d.get("amount", "")).replace(",", "").replace("₹", ""))
        except ValueError:
            amt = None
        return desc, amt

    def do_GET(self):
        p = self.path.split("?")[0]
        if p in ("/", "/index.html"):
            with open(os.path.join(BASE, "index.html"), "rb") as f:
                return self.send(200, f.read(), "text/html; charset=utf-8")
        if not self.authed():
            return self.send(401, {"error": "login"})
        if p == "/api/entries":
            with db() as c:
                rows = [dict(r) for r in c.execute("SELECT * FROM entries ORDER BY id DESC")]
            return self.send(200, rows)
        if p == "/api/export.csv":
            out = io.StringIO()
            w = csv.writer(out)
            w.writerow(["No", "Description", "Amount", "Received", "Date"])
            tot = rec = 0
            with db() as c:
                for r in c.execute("SELECT * FROM entries ORDER BY id"):
                    w.writerow([r["id"], r["description"], r["amount"], "Yes" if r["checked"] else "No",
                                time.strftime("%d-%m-%Y %H:%M", time.localtime(r["created"]))])
                    tot += r["amount"]; rec += r["amount"] if r["checked"] else 0
            w.writerow([]); w.writerow(["", "Total", tot]); w.writerow(["", "Received", rec])
            w.writerow(["", "Pending", tot - rec]); w.writerow([]); w.writerow(["", "Aaher Diary – Megasoft Bhusawal"])
            return self.send(200, "﻿" + out.getvalue(), "text/csv; charset=utf-8",
                             {"Content-Disposition": 'attachment; filename="aaher-diary.csv"'})
        self.send(404, {"error": "not found"})

    def do_POST(self):
        p = self.path.split("?")[0]
        if p == "/api/login":
            if str(self.body().get("pin", "")) == PIN:
                return self.send(200, {"ok": True}, extra={
                    "Set-Cookie": f"ad={TOKEN}; Path=/; Max-Age=31536000; HttpOnly; SameSite=Lax"})
            time.sleep(1)
            return self.send(403, {"error": "wrong pin"})
        if not self.authed():
            return self.send(401, {"error": "login"})
        if p == "/api/entries":
            desc, amt = self.clean(self.body())
            if not desc or amt is None:
                return self.send(400, {"error": "description and amount required"})
            with db() as c:
                cur = c.execute("INSERT INTO entries(description,amount,checked,created) VALUES(?,?,0,?)",
                                (desc, amt, int(time.time())))
            return self.send(200, {"id": cur.lastrowid})
        self.send(404, {"error": "not found"})

    def do_PUT(self):
        if not self.authed():
            return self.send(401, {"error": "login"})
        try:
            eid = int(self.path.rstrip("/").split("/")[-1])
        except ValueError:
            return self.send(404, {"error": "not found"})
        d = self.body()
        with db() as c:
            if "checked" in d:
                c.execute("UPDATE entries SET checked=? WHERE id=?", (1 if d["checked"] else 0, eid))
            if "description" in d or "amount" in d:
                desc, amt = self.clean(d)
                if not desc or amt is None:
                    return self.send(400, {"error": "description and amount required"})
                c.execute("UPDATE entries SET description=?, amount=? WHERE id=?", (desc, amt, eid))
        self.send(200, {"ok": True})

    def do_DELETE(self):
        if not self.authed():
            return self.send(401, {"error": "login"})
        try:
            eid = int(self.path.rstrip("/").split("/")[-1])
        except ValueError:
            return self.send(404, {"error": "not found"})
        with db() as c:
            c.execute("DELETE FROM entries WHERE id=?", (eid,))
        self.send(200, {"ok": True})


if __name__ == "__main__":
    print(f"Aaher Diary running on port {PORT}")
    ThreadingHTTPServer(("0.0.0.0", PORT), H).serve_forever()
