package com.assessforge.proedge.feature.games.board

import com.assessforge.proedge.ui.question.BoardView
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/** Hands the drawings of this feature to the question screen. */
@Module
@InstallIn(SingletonComponent::class)
internal interface BoardsModule {
    @Binds @IntoSet fun chart(view: ChartView): BoardView
    @Binds @IntoSet fun schedule(view: ScheduleView): BoardView
    @Binds @IntoSet fun chain(view: ChainView): BoardView
    @Binds @IntoSet fun routing(view: RoutingView): BoardView
    @Binds @IntoSet fun loop(view: LoopView): BoardView
    @Binds @IntoSet fun symbols(view: SymbolsView): BoardView
    @Binds @IntoSet fun digits(view: DigitView): BoardView
    @Binds @IntoSet fun dots(view: DotsView): BoardView
    @Binds @IntoSet fun motion(view: MotionView): BoardView
}
