package com.example

import android.app.Application
import androidx.room.Room
import com.example.data.local.PreferencesRepository
import com.example.data.local.SafiDatabase
import com.example.data.network.MediaDownloader
import com.example.data.network.VideoExtractorService
import com.example.data.repository.DownloadRepository

import com.example.ads.AdMobManager
import com.example.data.music.MusicLibraryRepository
import com.example.player.music.MusicAudioEngine
import com.example.player.music.MusicPlaybackController
import com.example.protection.AdultDomainDatabase
import com.example.protection.ContentProtectionEngine

class SafiApplication : Application() {

    val database: SafiDatabase by lazy {
        Room.databaseBuilder(
            applicationContext,
            SafiDatabase::class.java,
            "safi_downloads.db"
        )
            .addMigrations(SafiDatabase.MIGRATION_1_2, SafiDatabase.MIGRATION_2_3)
            .build()
    }

    val preferencesRepository: PreferencesRepository by lazy {
        PreferencesRepository(applicationContext)
    }

    val adultDomainDatabase: AdultDomainDatabase by lazy {
        AdultDomainDatabase(preferencesRepository)
    }

    val contentProtectionEngine: ContentProtectionEngine by lazy {
        ContentProtectionEngine(domainDatabase = adultDomainDatabase)
    }

    val downloadRepository: DownloadRepository by lazy {
        DownloadRepository(
            context = applicationContext,
            dao = database.downloadRecordDao(),
            linkHistoryDao = database.linkHistoryDao(),
            preferencesRepository = preferencesRepository,
            extractorService = VideoExtractorService(),
            mediaDownloader = MediaDownloader(applicationContext),
            contentProtectionEngine = contentProtectionEngine
        )
    }

    val musicAudioEngine: MusicAudioEngine by lazy {
        MusicAudioEngine()
    }

    val musicLibraryRepository: MusicLibraryRepository by lazy {
        MusicLibraryRepository(
            context = applicationContext,
            downloadRecordDao = database.downloadRecordDao()
        )
    }

    val musicSleepTimerManager: com.example.player.music.MusicSleepTimerManager by lazy {
        com.example.player.music.MusicSleepTimerManager(context = applicationContext)
    }

    val musicPlaybackController: MusicPlaybackController by lazy {
        MusicPlaybackController(
            context = applicationContext,
            repository = musicLibraryRepository,
            audioEngine = musicAudioEngine,
            sleepTimerManager = musicSleepTimerManager
        )
    }

    val adMobManager: AdMobManager by lazy {
        AdMobManager(applicationContext)
    }
}
