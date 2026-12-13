"""A GitHub App's JWT, signed with its RSA private key using the Python standard library only: the kit's local token
minting and the review gate's posting workflow both sign with it."""

import base64
import hashlib
import json
import re
import time

JWT_LIFETIME = 540
SHA256_DIGEST_INFO = bytes.fromhex("3031300d060960864801650304020105000420")


def pem_der(pem):
    try:
        return base64.b64decode(re.sub(r"-----[^-]+-----|\s", "", pem), validate=True)
    except ValueError:
        raise ValueError("The key is not PEM.") from None


def der_items(data):
    """The (tag, value) pairs of a DER sequence body."""
    items, position = [], 0
    while position < len(data):
        tag, length = data[position], data[position + 1]
        position += 2
        if length & 0x80:
            count = length & 0x7F
            length = int.from_bytes(data[position:position + count], "big")
            position += count
        if position + length > len(data):
            raise ValueError("truncated DER")
        items.append((tag, data[position:position + length]))
        position += length
    return items


def private_key(stored):
    """RSA numbers (n, e, d, p, q, dp, dq, qinv) from base64 DER or PEM, in PKCS#1 or PKCS#8 form."""
    try:
        (tag, body), = der_items(pem_der(stored))
        fields = der_items(body)
        if len(fields) >= 3 and fields[1][0] == 0x30 and fields[2][0] == 0x04:
            (tag, body), = der_items(fields[2][1])
            fields = der_items(body)
        numbers = [int.from_bytes(value, "big") for kind, value in fields if kind == 0x02]
        if tag != 0x30 or len(numbers) < 9:
            raise ValueError("not an RSA private key")
    except (ValueError, IndexError):
        raise ValueError("The key is not an RSA private key.") from None
    return tuple(numbers[1:9])


def rs256(key, message):
    """RSASSA-PKCS1-v1_5 with SHA-256 (RFC 8017), using the CRT numbers."""
    n, _e, _d, p, q, dp, dq, qinv = key
    size = (n.bit_length() + 7) // 8
    digest = SHA256_DIGEST_INFO + hashlib.sha256(message).digest()
    encoded = int.from_bytes(b"\x00\x01" + b"\xff" * (size - len(digest) - 3) + b"\x00" + digest, "big")
    first, second = pow(encoded, dp, p), pow(encoded, dq, q)
    signature = second + (qinv * (first - second) % p) * q
    return signature.to_bytes(size, "big")


def base64url(data):
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def app_jwt(client_id, key, now=None):
    """A JWT GitHub accepts for the app: issued 60 seconds back for clock drift, valid under 10 minutes."""
    now = int(time.time() if now is None else now)
    header = base64url(json.dumps({"alg": "RS256", "typ": "JWT"}, separators=(",", ":")).encode("utf-8"))
    claims = {"iat": now - 60, "exp": now + JWT_LIFETIME, "iss": client_id}
    payload = base64url(json.dumps(claims, separators=(",", ":")).encode("utf-8"))
    signing_input = f"{header}.{payload}".encode("ascii")
    return f"{header}.{payload}.{base64url(rs256(key, signing_input))}"
