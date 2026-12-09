package com.gastroflow.phone.data.settings

/** Where the server is. The default works in the Android emulator (10.0.2.2 is the host PC). */
data class ServerConfig(
    val host: String = DEFAULT_HOST,
    val port: Int = DEFAULT_PORT,
) {
    val url: String get() = "ws://$host:$port"

    companion object {
        const val DEFAULT_HOST = "10.0.2.2"
        const val DEFAULT_PORT = 3000

        /** Valid when the host is not blank, has no spaces or `/`, and the port is 1..65535. */
        fun validate(host: String, portText: String): ServerConfig? {
            val cleanHost = host.trim()
            val port = portText.trim().toIntOrNull() ?: return null
            if (cleanHost.isEmpty() || cleanHost.any { it.isWhitespace() || it == '/' || it == ':' }) return null
            if (port !in 1..65535) return null
            return ServerConfig(cleanHost, port)
        }

        /** Reads what the waiter typed: `ws://192.168.1.5:3000`, `192.168.1.5:3000` or `192.168.1.5`. */
        fun parse(text: String): ServerConfig? {
            val rest = text.trim().removePrefix("ws://").trimEnd('/')
            val host = rest.substringBefore(':')
            val port = if (':' in rest) rest.substringAfter(':') else DEFAULT_PORT.toString()
            return validate(host, port)
        }
    }
}
