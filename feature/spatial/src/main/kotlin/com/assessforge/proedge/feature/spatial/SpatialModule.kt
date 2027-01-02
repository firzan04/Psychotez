package com.assessforge.proedge.feature.spatial

import com.assessforge.proedge.ui.question.BoardView
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/** Hands the drawings of this feature to the question screen. */
@Module
@InstallIn(SingletonComponent::class)
internal interface SpatialModule {
    @Binds @IntoSet fun tiles(view: TilesView): BoardView
    @Binds @IntoSet fun holes(view: HolesView): BoardView
    @Binds @IntoSet fun sheets(view: SheetsView): BoardView
    @Binds @IntoSet fun pairs(view: PairsView): BoardView
    @Binds @IntoSet fun face(view: FaceView): BoardView
    @Binds @IntoSet fun cube(view: CubeChoiceView): BoardView
}
