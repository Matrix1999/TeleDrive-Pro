"""Reject release APKs missing JSch's dynamically loaded implementations."""
import struct
import sys
import zipfile

REQUIRED = {
    "JSch", "Session", "KeyExchange", "HostKeyRepository",
    "bc/SignatureEd25519", "bc/KeyPairGenEdDSA", "bc/XDH",
    "jce/Random", "UserAuthNone", "UserAuthPassword", "UserAuthPublicKey",
    "DHEC256", "DHG14256", "DHGEX256", "jce/AES128CTR", "jce/AES256GCM",
    "jce/HMACSHA256", "jce/SignatureECDSA256", "jce/SignatureRSASHA256",
    "jce/SHA256", "jce/KeyPairGenRSA", "jbcrypt/JBCrypt",
}

def classes(data):
    if data[:4] != b"dex\n":
        raise ValueError("Invalid DEX")
    def u32(offset):
        return struct.unpack_from("<I", data, offset)[0]
    strings, types, count = u32(60), u32(68), u32(96)
    defs = u32(100)
    for i in range(count):
        type_index = u32(defs + 32 * i)
        string_index = u32(types + 4 * type_index)
        offset = u32(strings + 4 * string_index)
        while data[offset] & 128:
            offset += 1
        offset += 1
        end = data.index(0, offset)
        yield data[offset:end].decode("utf-8", "replace")

def main(path):
    with zipfile.ZipFile(path) as apk:
        found = set()
        for name in apk.namelist():
            if name.startswith("classes") and name.endswith(".dex") and "/" not in name:
                found.update(classes(apk.read(name)))
    missing = sorted(n for n in REQUIRED if "Lcom/jcraft/jsch/" + n + ";" not in found)
    if missing:
        raise SystemExit("Missing SFTP runtime classes: " + ", ".join(missing))
    print("SFTP runtime class preservation verified.")

if __name__ == "__main__":
    main(sys.argv[1])
