package com.assessforge.proedge.core.session

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.db.QuestionStore
import id.psychotez.progress.ProgressDatabase
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

@Module
@InstallIn(SingletonComponent::class)
internal object SessionModule {
    @Provides @Singleton fun clock(@ApplicationContext context: Context): SessionClock = PhoneClock(context)
    @Provides @Singleton fun content(@ApplicationContext context: Context) = PracticeContent(context)
    @Provides @Singleton fun loader(store: QuestionStore, content: ContentDatabase) = QuestionLoader(store, content)
    @Provides @Singleton fun feeder(content: ContentDatabase, practice: PracticeContent, progress: ProgressDatabase) = Feeder(content, practice, progress.progress())

    @Provides @Singleton fun mistakes(progress: ProgressDatabase, loader: QuestionLoader, clock: SessionClock) = MistakeBook(progress, loader, clock)

    @Provides @Singleton fun past(progress: ProgressDatabase) = PastWork(progress.progress())

    /** Outlives every screen, so that the last answer is still saved when the user closes the app. */
    @Provides @Singleton
    fun runs(progress: ProgressDatabase, practice: PracticeContent, feeder: Feeder, loader: QuestionLoader, clock: SessionClock, listener: RunListener) =
        RunStore(progress, practice, feeder, loader, clock, CoroutineScope(SupervisorJob() + Dispatchers.Default), listener)
}
