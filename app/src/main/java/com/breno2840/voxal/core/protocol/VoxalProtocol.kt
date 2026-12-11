package com.breno2840.voxal.core.protocol

/**
 * Wire-protocol constants shared with the original Voxal application.
 *
 * Keep this version aligned with ErwannRobin/Voxal's PROTOCOL_VERSION.
 * Messages added here must remain additive and tolerant for mixed-version rooms.
 */
object VoxalProtocol {
    const val VERSION = 5
    const val APP_VERSION = "0.1.0"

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
