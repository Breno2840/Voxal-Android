package com.breno2840.voxal.core.protocol

/**
 * Wire-protocol constants from ErwannRobin/Voxal.
 *
 * Protocol version is independent from the Android app version. Keep all
 * additions backward-compatible: older Voxal clients ignore unknown messages.
 */
object VoxalProtocol {
    const val VERSION = 5
    const val APP_VERSION = "0.1.0"

    const val HOST_HEARTBEAT_INTERVAL_MS = 2_000L
    const val HOST_HEARTBEAT_TIMEOUT_MS = 7_000L

    object Message {
        const val HELLO = "hello"
        const val PSEUDO_ASSIGNED = "pseudo-assigned"
        const val PEER_LIST = "peer-list"
        const val PEER_JOINED = "peer-joined"
        const val PEER_LEFT = "peer-left"
        const val PEER_RENAMED = "peer-renamed"
        const val TALKING = "talking"
        const val HEARTBEAT = "heartbeat"
        const val REDIRECT = "redirect"
        const val ROOM_PUBLISHED = "room-published"
        const val CHAT = "chat"
        const val CHAT_HISTORY = "chat-history"
        const val CHAT_EDIT = "chat-edit"
        const val CHAT_REACT = "chat-react"
        const val CHAT_TYPING = "chat-typing"
    }
}
