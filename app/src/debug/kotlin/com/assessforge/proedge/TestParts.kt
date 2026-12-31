package com.assessforge.proedge

import com.assessforge.proedge.core.assets.AssetPackRepository
import com.assessforge.proedge.core.assets.StorageRootProvider
import com.assessforge.proedge.core.audio.AudioHealthRegistry
import com.assessforge.proedge.core.audio.UnifiedAudioEngine
import com.assessforge.proedge.core.database.AssetPackDao
import com.assessforge.proedge.core.database.DeviceDatabase
import com.assessforge.proedge.core.importer.ContentPictures
import com.assessforge.proedge.core.importer.DemoSet
import com.assessforge.proedge.core.importer.ImportFolders
import com.assessforge.proedge.core.importer.LibraryRepository
import com.assessforge.proedge.core.importer.SheetImporter
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.db.QuestionStore
import id.psychotez.content.db.ReviewStore
import id.psychotez.content.imports.Catalogue

/** Lets the instrumented tests reach the same objects that the app uses. Debug builds only. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface TestParts {
    fun packs(): AssetPackRepository
    fun packDao(): AssetPackDao
    fun database(): DeviceDatabase
    fun storage(): StorageRootProvider
    fun audio(): UnifiedAudioEngine
    fun audioHealth(): AudioHealthRegistry
    fun content(): ContentDatabase
    fun library(): LibraryRepository
    fun folders(): ImportFolders
    fun sheets(): SheetImporter
    fun demo(): DemoSet
    fun questions(): QuestionStore
    fun review(): ReviewStore
    fun catalogue(): Catalogue
    fun pictures(): ContentPictures
}
