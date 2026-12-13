package com.adamoutler.ssh.network

import net.schmizz.sshj.AndroidConfig

/**
 * Hardened SSH client configuration enforcing the Hostile Wire security invariant.
 *
 * This configuration extends [AndroidConfig] and proactively purges deprecated,
 * cryptographically broken, or vulnerable algorithms during initialization:
 * - **Key Exchange**: Strips legacy SHA-1 and Diffie-Hellman Group 1 (768/1024-bit) key exchanges
 *   (e.g., `diffie-hellman-group1-sha1`, `diffie-hellman-group14-sha1`) to eliminate susceptibility
 *   to Logjam and collision attacks. Also excludes `sntrup761x25519-sha512@openssh.com` because
 *   SSHJ 0.40.0's `KeyExchanger.gotNewKeys()` hardcodes `mpint` encoding for `K`, whereas OpenSSH's
 *   hybrid PQ KEX mandates `string` encoding (causing ~50.4% `KeyExchange signature verification failed`
 *   and key-derivation failures whenever `K[0] >= 0x80` or `K[0] == 0x00`).
 * - **Ciphers**: Strips 64-bit block ciphers such as Triple-DES (`3des-cbc`, `3des-ctr`) and
 *   Blowfish (`blowfish-cbc`, `blowfish-ctr`) to eliminate vulnerability to the Sweet32 attack.
 *   Also strictly purges all legacy cipher block chaining (`-cbc`) ciphers to mitigate
 *   padding oracle and plaintext recovery attacks on the hostile wire.
 * - **MACs**: Strips MD5 and SHA-1 based message authentication codes (e.g., `hmac-md5`, `hmac-sha1`)
 *   to mitigate collision and hash downgrade vulnerabilities.
 *
 * Only modern, hardened, RFC-compliant cryptographic suites (Curve25519, ECDH NIST curves,
 * DH Group 14/16/18 SHA-2, AES-GCM / AES-CTR, and HMAC-SHA2-256/512) are permitted by default.
 * When [allowLegacyAlgorithms] is true, legacy algorithms are retained for compatibility
 * with older legacy infrastructure.
 */
class SecureSshConfig(val allowLegacyAlgorithms: Boolean = false) : AndroidConfig() {
    init {
        keyExchangeFactories = if (allowLegacyAlgorithms) {
            keyExchangeFactories.filterNot { it.name == "sntrup761x25519-sha512@openssh.com" }
        } else {
            keyExchangeFactories.filterNot { factory ->
                val name = factory.name.lowercase()
                name.contains("sha1") || name.contains("group1-") || name == "sntrup761x25519-sha512@openssh.com"
            }
        }

        if (!allowLegacyAlgorithms) {
            cipherFactories = cipherFactories.filterNot { factory ->
                val name = factory.name.lowercase()
                name.contains("3des") || name.contains("blowfish") || name.contains("cbc")
            }

            macFactories = macFactories.filterNot { factory ->
                val name = factory.name.lowercase()
                name.contains("sha1") || name.contains("md5")
            }
        }

        keepAliveProvider = net.schmizz.keepalive.KeepAliveProvider.KEEP_ALIVE
    }
}
