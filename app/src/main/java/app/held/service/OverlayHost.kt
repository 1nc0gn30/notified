package app.held.service

object OverlayHost {
    @Volatile private var controller: OverlayController? = null

    fun attach(next: OverlayController) {
        controller = next
    }

    fun detach(current: OverlayController) {
        if (controller === current) controller = null
    }

    fun refresh() {
        controller?.requestRefresh()
    }
}
