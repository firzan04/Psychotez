package com.assessforge.proedge.core.engine

import android.content.Context
import com.assessforge.proedge.core.session.Feeder
import com.assessforge.proedge.core.session.FreePractice
import com.assessforge.proedge.core.session.QuestionLoader
import com.assessforge.proedge.core.session.RunListener
import com.assessforge.proedge.core.session.SessionClock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import id.psychotez.content.db.ContentDatabase
import id.psychotez.progress.ProgressDatabase
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

@Module
@InstallIn(SingletonComponent::class)
internal object EngineModule {
    @Provides @Singleton fun settings(@ApplicationContext context: Context) = AppSettings(context)
    @Provides @Singleton
    fun engine(db: ProgressDatabase, content: ContentDatabase, feeder: Feeder, loader: QuestionLoader, clock: SessionClock, settings: AppSettings) =
        EngineStore(db, content, feeder, loader, clock, settings, CoroutineScope(SupervisorJob() + Dispatchers.Default))
    @Provides fun listener(engine: EngineStore): RunListener = engine
    @Provides fun freePractice(engine: EngineStore): FreePractice = engine
}

/** The widget, as far as the Today page has to know it. The feature with the widgets fills this in. */
interface HomeWidget {
    /** One of the widgets is on the home screen. */
    fun placed(): Boolean
    /** Asks the launcher to offer the widget. False when it cannot. Some launchers say yes and then do nothing. */
    fun pin(): Boolean
}
