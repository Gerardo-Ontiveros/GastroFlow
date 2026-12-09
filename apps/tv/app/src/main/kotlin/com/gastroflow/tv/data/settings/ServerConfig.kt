package com.gastroflow.tv.data.settings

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
            if (cleanHost.isEmpty() || cleanHost.any { it.isWhitespace() || it == '/' }) return null
            if (port !in 1..65535) return null
            return ServerConfig(cleanHost, port)
        }
    }
}
