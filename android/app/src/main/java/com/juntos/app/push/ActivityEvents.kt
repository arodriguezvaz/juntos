package com.juntos.app.push

import kotlinx.coroutines.flow.MutableSharedFlow

object ActivityEvents {
    val refresh = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
}
