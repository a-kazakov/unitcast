package net.akazakov.unitcast.model

import kotlinx.coroutines.CompletableDeferred
import net.akazakov.unitcast.model.LocalModel.Reply
import net.akazakov.unitcast.model.LocalModel.Status

/** Says what it was told to say. */
internal class FakeModel(
    var now: Status = Status.Unavailable,
    private val reply: (String) -> Reply = { Reply.Text("") },
) : LocalModel {
    /** The instructions and the phrases that it has got. */
    val asked = mutableListOf<Pair<String, String>>()

    /** What the system does with a download. */
    val download = CompletableDeferred<Status>()

    override suspend fun status(): Status = now

    override suspend fun answer(instruction: String, phrase: String): Reply {
        asked += instruction to phrase
        return reply(phrase)
    }

    override suspend fun download() {
        now = download.await()
    }
}
