#!/usr/bin/env python3
"""
RokuPad mock ECP server: pretends to be a Roku TV so the app's logic can be
tested without the real TV.

  HTTP on --port (default 8060): serves fixtures for /query/* and accepts
  POST /keypress/*, /keydown/*, /keyup/*, /launch/*, /search/browse, logging
  each request path in arrival order to --log (one per line).

  SSDP responder on --ssdp-port (default 1900): answers "ST: roku:ecp"
  M-SEARCH packets with a LOCATION pointing at the HTTP server. With
  --ssdp-bind 239.255.255.250 it joins the multicast group (real network);
  with 127.0.0.1 it answers unicast on loopback (used by the JVM tests).

Flags:
  --limited        keypresses return 403 + "ECP command not allowed in Limited mode"
  --limited-401    keypresses return 401 with an empty body
  --slow-ms N      wait N ms before answering each request
  --drop-every N   close the connection without answering on every Nth POST
  --serial X       serial number reported in device-info and SSDP USN
  --standby        device-info reports power-mode Ready (standby)
  --no-apps        /query/apps and /query/active-app return 404

Only the Python 3 standard library is used. Stop with Ctrl+C.
"""
import argparse
import os
import socket
import struct
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HERE = os.path.dirname(os.path.abspath(__file__))


class State:
    def __init__(self, args):
        self.args = args
        self.lock = threading.Lock()
        self.post_count = 0
        self.power_on = not args.standby
        self.fixtures = args.fixtures

    def fixture(self, name):
        path = os.path.join(self.fixtures, name)
        if not os.path.isfile(path):
            return None
        with open(path, "rb") as f:
            return f.read()

    def log(self, line):
        with self.lock:
            if self.args.log:
                with open(self.args.log, "a", encoding="utf-8") as f:
                    f.write(line + "\n")
            if not self.args.quiet:
                print(line, flush=True)


def make_handler(state):
    a = state.args

    class Handler(BaseHTTPRequestHandler):
        server_version = "Roku/mock"
        sys_version = ""

        def log_message(self, fmt, *args):  # silence default stderr logging
            pass

        def _send(self, code, body=b"", ctype="text/xml; charset=utf-8"):
            self.send_response(code)
            self.send_header("Content-Type", ctype)
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            if body:
                self.wfile.write(body)

        def _slow(self):
            if a.slow_ms > 0:
                time.sleep(a.slow_ms / 1000.0)

        def do_GET(self):
            self._slow()
            path = self.path.lstrip("/")
            state.log("GET " + path)
            if path == "query/device-info":
                body = state.fixture("device-info.xml") or b"<device-info/>"
                text = body.decode("utf-8")
                if a.serial:
                    import re
                    text = re.sub(r"<serial-number>[^<]*</serial-number>", "<serial-number>%s</serial-number>" % a.serial, text)
                if not state.power_on:
                    import re
                    text = re.sub(r"<power-mode>[^<]*</power-mode>", "<power-mode>Ready</power-mode>", text)
                return self._send(200, text.encode("utf-8"))
            if path in ("query/apps", "query/active-app"):
                if a.no_apps:
                    return self._send(404)
                body = state.fixture(path.split("/")[1] + ".xml")
                return self._send(200, body) if body is not None else self._send(404)
            if path.startswith("query/icon/"):
                if a.limited or a.limited_401:
                    return self._blocked()
                app_id = path[len("query/icon/"):]
                body = state.fixture("icon-%s.png" % app_id) or state.fixture("icon-default.png")
                return self._send(200, body, "image/png") if body else self._send(404)
            return self._send(404)

        def _blocked(self):
            if a.limited_401:
                return self._send(401)
            return self._send(403, b"ECP command not allowed in Limited mode", "text/plain")

        def do_POST(self):
            self._slow()
            length = int(self.headers.get("Content-Length") or 0)
            if length:
                self.rfile.read(length)
            path = self.path.lstrip("/")
            with state.lock:
                state.post_count += 1
                n = state.post_count
            if a.drop_every and n % a.drop_every == 0:
                state.log("DROP " + path)
                self.close_connection = True
                try:
                    self.connection.shutdown(socket.SHUT_RDWR)
                except OSError:
                    pass
                return
            gated = path.startswith(("keypress/", "keydown/", "keyup/"))
            if gated and (a.limited or a.limited_401):
                state.log("BLOCKED " + path)
                return self._blocked()
            if gated or path.startswith("launch/") or path.startswith("search/browse"):
                state.log("POST " + path)
                if path == "keypress/PowerOff":
                    state.power_on = False
                elif path in ("keypress/PowerOn",):
                    state.power_on = True
                elif path == "keypress/Power":
                    state.power_on = not state.power_on
                return self._send(200)
            state.log("POST404 " + path)
            return self._send(404)

    return Handler


def ssdp_socket(a):
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM, socket.IPPROTO_UDP)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    if a.ssdp_bind.startswith("239."):
        sock.bind(("", a.ssdp_port))
        mreq = struct.pack("4sl", socket.inet_aton(a.ssdp_bind), socket.INADDR_ANY)
        sock.setsockopt(socket.IPPROTO_IP, socket.IP_ADD_MEMBERSHIP, mreq)
    else:
        sock.bind((a.ssdp_bind, a.ssdp_port))
    return sock


def ssdp_responder(state, sock, http_host, http_port):
    a = state.args
    serial = a.serial or "X00000ROKUPAD"
    while True:
        data, addr = sock.recvfrom(2048)
        text = data.decode("utf-8", "replace")
        if not text.upper().startswith("M-SEARCH") or "roku:ecp" not in text.lower():
            continue
        state.log("SSDP M-SEARCH from %s:%d" % addr)
        reply = (
            "HTTP/1.1 200 OK\r\n"
            "Cache-Control: max-age=3600\r\n"
            "ST: roku:ecp\r\n"
            "LOCATION: http://%s:%d/\r\n"
            "USN: uuid:roku:ecp:%s\r\n"
            "\r\n" % (http_host, http_port, serial)
        )
        sock.sendto(reply.encode("ascii"), addr)


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--host", default="127.0.0.1", help="HTTP bind address (default 127.0.0.1)")
    p.add_argument("--port", type=int, default=8060)
    p.add_argument("--advertise-host", default=None, help="host put in SSDP LOCATION (default: --host)")
    p.add_argument("--ssdp-port", type=int, default=1900)
    p.add_argument("--ssdp-bind", default="127.0.0.1", help="127.0.0.1 for tests, 239.255.255.250 to join multicast")
    p.add_argument("--no-ssdp", action="store_true")
    p.add_argument("--fixtures", default=os.path.join(HERE, "fixtures"))
    p.add_argument("--log", default=None, help="append each request to this file")
    p.add_argument("--ready-file", default=None, help="write '<http port> <ssdp port>' here once listening")
    p.add_argument("--quiet", action="store_true")
    p.add_argument("--limited", action="store_true")
    p.add_argument("--limited-401", action="store_true")
    p.add_argument("--slow-ms", type=int, default=0)
    p.add_argument("--drop-every", type=int, default=0)
    p.add_argument("--serial", default=None)
    p.add_argument("--standby", action="store_true")
    p.add_argument("--no-apps", action="store_true")
    args = p.parse_args(argv)

    state = State(args)
    server = ThreadingHTTPServer((args.host, args.port), make_handler(state))
    port = server.server_address[1]
    ssdp_port = 0
    if not args.no_ssdp:
        sock = ssdp_socket(args)
        ssdp_port = sock.getsockname()[1]
        t = threading.Thread(target=ssdp_responder, args=(state, sock, args.advertise_host or args.host, port), daemon=True)
        t.start()
    if args.ready_file:
        with open(args.ready_file, "w") as f:
            f.write("%d %d" % (port, ssdp_port))
    if not args.quiet:
        print("mock ECP on http://%s:%d/ (SSDP %s)" % (args.host, port, "off" if args.no_ssdp else "%s:%d" % (args.ssdp_bind, args.ssdp_port)), flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    sys.exit(main())
