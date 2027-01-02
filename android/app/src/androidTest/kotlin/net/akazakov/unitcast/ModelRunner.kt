package net.akazakov.unitcast

import android.app.Application
import android.content.Context
import androidx.test.runner.AndroidJUnitRunner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import net.akazakov.unitcast.data.CrashReports
import net.akazakov.unitcast.model.LocalModel

/** Starts the app with a model that works until a test lets it answer. */
class ModelRunner : AndroidJUnitRunner() {
    override fun newApplication(loader: ClassLoader, name: String, context: Context): Application =
        super.newApplication(loader, ModelApplication::class.java.name, context)
}

class ModelApplication : UnitcastApplication() {
    val model = PendingModel()

    override fun createServices() =
        Services(this, crashes = CrashReports(this).also(CrashReports::install), model = model)
}

class PendingModel : LocalModel {
    /** One question to the model. */
    class Question(val phrase: String) {
        val answer = CompletableDeferred<String>()

        /** Whether the app has stopped waiting before there was an answer. */
        val isCancelled = CompletableDeferred<Boolean>()
    }

    val questions = Channel<Question>(Channel.UNLIMITED)

    override suspend fun status() = LocalModel.Status.Available

    override suspend fun answer(instruction: String, phrase: String): LocalModel.Reply {
        val question = Question(phrase)
        questions.send(question)
        try {
            return LocalModel.Reply.Text(question.answer.await())
        } finally {
            question.isCancelled.complete(!question.answer.isCompleted)
        }
    }

    override suspend fun download() = Unit
}
