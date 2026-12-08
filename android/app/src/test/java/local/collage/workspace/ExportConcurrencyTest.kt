package local.collage.workspace

import local.collage.workspace.export.ExportSession
import local.collage.workspace.layout.PixelSize
import org.junit.Assert.assertEquals
import org.junit.Test

class ExportConcurrencyTest {
    @Test
    fun pageConcurrencyFollowsCanvasPixelBudget() {
        assertEquals(2, ExportSession.pageConcurrency(PixelSize(1440, 1920), pageCount = 6))
        assertEquals(2, ExportSession.pageConcurrency(PixelSize(3000, 4000), pageCount = 6))
        assertEquals(1, ExportSession.pageConcurrency(PixelSize(6144, 6144), pageCount = 6))
        assertEquals(1, ExportSession.pageConcurrency(PixelSize(1440, 1920), pageCount = 1))
    }

    @Test
    fun pageConcurrencyClampsOversizedCanvasBeforeBudgeting() {
        // 6144 × 61440 clamps to the 6144 px cap and still renders strictly one page at a time.
        assertEquals(1, ExportSession.pageConcurrency(PixelSize(6144, 61440), pageCount = 4))
    }
}
