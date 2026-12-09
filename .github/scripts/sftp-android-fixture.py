"""Loopback-only, read-only SFTP fixture for the Android release smoke test."""
import base64
import hashlib
import io
import os
import posixpath
import secrets
import socket
import stat
import sys
import threading
import time
from pathlib import Path

import paramiko
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ed25519

PAYLOAD = b"TeleDrive Android runtime smoke fixture\n"
PASSWORD = secrets.token_hex(24)

class Login(paramiko.ServerInterface):
    def get_allowed_auths(self, username):
        return "password"

    def check_auth_password(self, username, password):
        return (paramiko.AUTH_SUCCESSFUL if username == "fixture" and
                secrets.compare_digest(password, PASSWORD) else paramiko.AUTH_FAILED)

    def check_channel_request(self, kind, chanid):
        return (paramiko.OPEN_SUCCEEDED if kind == "session" else
                paramiko.OPEN_FAILED_ADMINISTRATIVELY_PROHIBITED)

class Files(paramiko.SFTPServerInterface):
    def canonicalize(self, path):
        return posixpath.normpath("/" + path.lstrip("/"))

    def stat(self, path):
        path = self.canonicalize(path)
        result = paramiko.SFTPAttributes()
        if path == "/":
            result.st_mode = stat.S_IFDIR | 0o500
            result.st_size = 0
        elif path == "/sample.txt":
            result.st_mode = stat.S_IFREG | 0o400
            result.st_size = len(PAYLOAD)
        else:
            return paramiko.SFTP_NO_SUCH_FILE
        result.st_mtime = 1700000000
        return result

    lstat = stat

    def list_folder(self, path):
        if self.canonicalize(path) != "/":
            return paramiko.SFTP_NO_SUCH_FILE
        info = self.stat("/sample.txt")
        info.filename = "sample.txt"
        return [info]

    def open(self, path, flags, attr):
        if flags & (os.O_WRONLY | os.O_RDWR | os.O_CREAT | os.O_TRUNC | os.O_APPEND):
            return paramiko.SFTP_PERMISSION_DENIED
        if self.canonicalize(path) != "/sample.txt":
            return paramiko.SFTP_NO_SUCH_FILE
        handle = paramiko.SFTPHandle(flags)
        handle.readfile = io.BytesIO(PAYLOAD)
        return handle

def serve_connection(sock, key):
    transport = paramiko.Transport(sock)
    try:
        transport.add_server_key(key)
        transport.set_subsystem_handler("sftp", paramiko.SFTPServer, Files)
        transport.start_server(server=Login())
        channel = transport.accept(20)
        if channel is not None:
            while transport.is_active() and not channel.closed:
                time.sleep(0.1)
    except (EOFError, OSError, paramiko.SSHException):
        # Negative tests intentionally disconnect before auth or reject a password.
        pass
    finally:
        transport.close()

def serve(listener, key):
    while True:
        sock, _ = listener.accept()
        threading.Thread(target=serve_connection, args=(sock, key), daemon=True).start()

def main():
    private = ed25519.Ed25519PrivateKey.generate().private_bytes(
        serialization.Encoding.PEM, serialization.PrivateFormat.OpenSSH,
        serialization.NoEncryption())
    keys = [paramiko.RSAKey.generate(2048), paramiko.ECDSAKey.generate(),
            paramiko.Ed25519Key.from_private_key(io.StringIO(private.decode("ascii")))]
    lines = []
    for key in keys:
        listener = socket.socket()
        listener.bind(("127.0.0.1", 0))
        listener.listen(8)
        digest = base64.b64encode(hashlib.sha256(key.asbytes()).digest()).decode().rstrip("=")
        lines.append(f"{listener.getsockname()[1]} SHA256:{digest} {PASSWORD}")
        threading.Thread(target=serve, args=(listener, key), daemon=True).start()
    destination = Path(sys.argv[1])
    temporary = destination.with_suffix(".tmp")
    temporary.write_text("\n".join(lines) + "\n", encoding="ascii")
    temporary.replace(destination)
    threading.Event().wait()

if __name__ == "__main__":
    main()
