package net.akazakov.unitcast.model

/** A language model that runs on the device. No call throws, except for a cancellation. */
interface LocalModel {
    suspend fun status(): Status

    /** What the model writes for the [phrase], or why it writes nothing. */
    suspend fun answer(instruction: String, phrase: String): Reply

    /** Asks the service of the device for its model, and returns when that is over, also if it failed. */
    suspend fun download()

    enum class Status { Available, Downloadable, Downloading, Unavailable }

    sealed interface Reply {
        class Text(val text: String) : Reply

        /** [details] are for the log: the code or the kind of the error. */
        class None(val reason: Refusal, val details: String = "") : Reply
    }
}

/** Why a phrase has no formula. The user sees the usual message, and the log the [label]. */
enum class Refusal(val label: String) {
    Off("switched off"),
    NoModel("no model on this device"),
    NotDownloaded("model not downloaded"),
    Downloading("model is being downloaded"),
    Busy("service busy"),
    Quota("quota used up"),
    Background("app in the background"),
    Failed("service failed"),
    ByModel("model refused"),
    ForeignNumber("foreign number"),
    NoAnswer("engine did not answer"),
}
