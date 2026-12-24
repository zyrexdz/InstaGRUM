package com.instagrum.local.model

import kotlinx.serialization.Serializable

@Serializable
data class Publishing(
    val poll: String = "", val prompt: String = "", val tag: String = "", val link: String = "",
    val ai: Boolean = false, val profileOnly: Boolean = false, val hideLikes: Boolean = false,
    val collaborator: FakePerson? = null, val soundtrack: Int = 0, val mono: Boolean = false,
    val title: String = "", val startMs: Long = 0, val lengthMs: Long = 0, val coverMs: Long = 0,
    val titleMs: Long = 0
)

@Serializable
data class Letter(val peer: FakePerson, val text: String, val at: Long, val own: Boolean = false,
                  val read: Boolean = false, val invitation: Boolean = false)

@Serializable
data class Sample(val time: Long, val followers: Long, val views: Long, val interactions: Long)

@Serializable
data class Community(
    val mail: List<Letter> = emptyList(), val friends: List<FakePerson> = emptyList(),
    val likedCreators: Set<String> = emptySet(),
    val history: List<Sample> = emptyList(),
    val memories: Map<String, String> = emptyMap()
) {
    fun deliver(letter: Letter) = copy(mail = (mail + letter).takeLast(250))
    fun accept(peer: FakePerson) = copy(friends = (listOf(peer) + friends).distinctBy { it.id }.take(80),
        mail = mail.map { if (it.peer.id == peer.id) it.copy(read = true) else it })
}

@Serializable
data class Room(val samples: List<Int> = emptyList(), val sampledAt: Int = -1,
                val question: String = "", val voters: Map<String, Boolean> = emptyMap(),
                val regulars: List<FakePerson> = emptyList(), val memories: Map<String, String> = emptyMap())

fun FakePerson.voice() = listOf("Photography", "Music", "Travel", "Style")[id.hashCode().mod(4)]

fun FakePerson.answer(text: String, memory: String?): String = when {
    text.contains("thanks", true) -> "Of course! See you on the next live."
    text.contains("?") -> when (voice()) {
        "Photography" -> "I’d go with the wide shot. What lens are you using?"
        "Music" -> "My vote is something with a slow beat."
        "Travel" -> "Outdoors, for sure!"
        else -> "The first look gets my vote."
    }
    memory != null -> "Still thinking about your post ‘$memory’. Any more like that coming?"
    else -> when (voice()) {
        "Music" -> "Hey! What are you listening to today?"
        "Travel" -> "Hey, where are you headed next?"
        "Style" -> "Hi! Any outfit ideas for the weekend?"
        else -> "Hi! Can you show us how you edit sometime?"
    }
}
