package com.vishnurajeevan.libroabs.storage

import com.vishnurajeevan.libroabs.models.Logger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.File

@OptIn(ExperimentalSerializationApi::class)
class RealStorage<T : Any>(
  initial: T,
  private val file: File,
  private val serializer: KSerializer<T>,
  private val dispatcher: CoroutineDispatcher,
  private val logger: Logger,
  private val dryRun: Boolean
) : Storage<T> {
  private val json = Json {
    prettyPrint = true
    ignoreUnknownKeys = true
  }

  private lateinit var _dryRunData: T

  private var data: T
    get() {
      return if (dryRun) _dryRunData
      else json.decodeFromString(serializer, file.readText())
    }
    set(value) {
      if (dryRun) {
        _dryRunData = value
      } else {
        file.writeText(json.encodeToString(serializer, value))
      }
    }

  private val mutex = Mutex()


  init {
    runBlocking {
      if (dryRun) {
        logger.v("Dry Run: Initializing storage ${file.path}")
        _dryRunData = initial
      }
      else if (!file.exists()) {
        logger.v("Creating storage for ${file.path}")
        withContext(Dispatchers.IO) {
          file.createNewFile()
          file.writeText(json.encodeToString(serializer, initial))
        }
      }
    }
  }

  override suspend fun getData(): T = withContext(dispatcher) { data }

  override suspend fun update(update: suspend (T) -> T) {
    mutex.withLock {
      val new = update(withContext(dispatcher) { data })
      logger.v("Writing storage ${file.path}")
      withContext(dispatcher) { data = new }
    }
  }

  class Factory<T : Any> : Storage.Factory<T> {
    override fun create(
      file: File,
      initial: T,
      serializer: KSerializer<T>,
      dispatcher: CoroutineDispatcher,
      logger: Logger,
      dryRun: Boolean
    ): Storage<T> =
      RealStorage(
        file = file,
        initial = initial,
        serializer = serializer,
        dispatcher = dispatcher,
        logger = logger,
        dryRun = dryRun
      )
  }
}