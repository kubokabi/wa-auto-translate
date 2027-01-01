package com.watranslate.app.translation

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

/**
 * 100% Free & On-Device translation engine powered by Google ML Kit.
 * Downloads language models once (~30MB per language), then runs fully offline.
 */
class MlKitTranslationEngine : TranslationEngine {

    private val modelManager = RemoteModelManager.getInstance()
    private val translators = mutableMapOf<String, Translator>()
    private val mutex = Mutex()

    override suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
        onStatus: ((String) -> Unit)?
    ): Result<String> {
        val mlSource = TranslateLanguage.fromLanguageTag(sourceLang)
            ?: return Result.failure(IllegalArgumentException("Bahasa sumber '$sourceLang' belum didukung ML Kit"))
        val mlTarget = TranslateLanguage.fromLanguageTag(targetLang)
            ?: return Result.failure(IllegalArgumentException("Bahasa target '$targetLang' belum didukung ML Kit"))

        return try {
            val translator = getOrCreateTranslator(mlSource, mlTarget)
            val downloaded = getDownloadedModelCodes()
            if (mlSource !in downloaded || mlTarget !in downloaded) {
                onStatus?.invoke("Mengunduh model ${SupportedLanguages.label(mlSource)} / ${SupportedLanguages.label(mlTarget)}...")
                val conditions = DownloadConditions.Builder().build()
                translator.downloadModelIfNeeded(conditions).await()
            }
            val output = translator.translate(text).await()
            Result.success(output)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getDownloadedModelCodes(): Set<String> {
        return try {
            val models = modelManager.getDownloadedModels(TranslateRemoteModel::class.java).await()
            models.map { it.language }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    suspend fun downloadModel(langCode: String): Result<Unit> {
        val mlCode = TranslateLanguage.fromLanguageTag(langCode)
            ?: return Result.failure(IllegalArgumentException("Bahasa tidak didukung: $langCode"))
        return try {
            val model = TranslateRemoteModel.Builder(mlCode).build()
            val conditions = DownloadConditions.Builder().build()
            modelManager.download(model, conditions).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteModel(langCode: String): Result<Unit> {
        val mlCode = TranslateLanguage.fromLanguageTag(langCode)
            ?: return Result.failure(IllegalArgumentException("Bahasa tidak didukung: $langCode"))
        return try {
            val model = TranslateRemoteModel.Builder(mlCode).build()
            modelManager.deleteDownloadedModel(model).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun getOrCreateTranslator(source: String, target: String): Translator {
        val key = "$source->$target"
        return mutex.withLock {
            translators.getOrPut(key) {
                val options = TranslatorOptions.Builder()
                    .setSourceLanguage(source)
                    .setTargetLanguage(target)
                    .build()
                Translation.getClient(options)
            }
        }
    }

    fun closeAll() {
        translators.values.forEach { it.close() }
        translators.clear()
    }
}
