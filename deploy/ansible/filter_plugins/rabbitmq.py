"""rabbitmq_password_hash: a password as RabbitMQ's definitions file stores it.

RabbitMQ loads its users from deploy/rabbitmq/definitions.json at boot, and a definitions file
holds password hashes, not passwords. The format (rabbit_password_hashing_sha256) is
base64(salt + sha256(salt + password)) with a 4-byte salt.

The salt is derived from the password itself, so the same password always gives the same hash:
the Secret holding the definitions then only changes (and RabbitMQ only restarts) when the
password does.
"""

import base64
import hashlib


def rabbitmq_password_hash(password):
    data = password.encode("utf-8")
    salt = hashlib.sha256(b"relieflink-rabbitmq-salt" + data).digest()[:4]
    return base64.b64encode(salt + hashlib.sha256(salt + data).digest()).decode("ascii")


class FilterModule:
    def filters(self):
        return {"rabbitmq_password_hash": rabbitmq_password_hash}
