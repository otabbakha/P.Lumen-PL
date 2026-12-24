package app.plumen.update

import app.plumen.update.NoteBlock.Heading
import app.plumen.update.NoteBlock.Paragraph
import app.plumen.update.NoteBlock.Picture
import app.plumen.update.NoteBlock.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseNotesTest {
    private val raw = "https://raw.githubusercontent.com/otabbakha/P.Lumen-PL/main/images"

    @Test fun stableNotes() {
        val notes = """
            Everything that changed since 0.3.6.

            ## After the update

            • No new setup.

            ## Highlights

            • Car pictures load again. The server often refuses at first.

            • Battery health, if your car reports it.

            • Miles and pounds.

            • A fourth one.

            ## New

            • Settings → Units and prices

            <p><img src="$raw/units.jpg" width="260" alt="Units and prices"></p>

            <img width="260" alt="Popup" src="https://github.com/user-attachments/assets/1" />

            • Last one
        """.trimIndent()
        val b = ReleaseNotes.parse(notes)
        assertEquals(
            listOf(
                Paragraph("Everything that changed since 0.3.6."),
                Heading("After the update"), Point("No new setup."),
                Heading("Highlights"), Point("Car pictures load again. The server often refuses at first."),
                Point("Battery health, if your car reports it."), Point("Miles and pounds."), Point("A fourth one."),
                Heading("New"), Point("Settings → Units and prices"), Picture("$raw/units.jpg", "Units and prices"), Point("Last one"),
            ), b,
        )
        assertEquals(listOf("Car pictures load again. The server often refuses at first.", "Battery health, if your car reports it.", "Miles and pounds."), ReleaseNotes.highlights(b))
    }

    @Test fun betaNotesHaveNoHighlights() {
        val b = ReleaseNotes.parse("Beta 0.3.8-beta.2. Test version.\r\n\r\nChanges since 0.3.7:\r\n\r\n- One (#89)\r\n- Two\r\n- Three\r\n- Four\r\n")
        assertEquals(listOf(Paragraph("Beta 0.3.8-beta.2. Test version."), Paragraph("Changes since 0.3.7:"), Point("One (#89)"), Point("Two"), Point("Three"), Point("Four")), b)
        assertEquals(listOf("One (#89)", "Two", "Three"), ReleaseNotes.highlights(b))
    }

    @Test fun signsAndTagsAreNotShown() {
        assertEquals(
            listOf(Paragraph("Back up first."), Point("3 < 5 kWh, see <https://example.org> and the page & more, on two lines"), Paragraph("a\nb")),
            ReleaseNotes.parse("<p align=\"center\"><b>Back up **first**.</b></p>\n<!-- not\nshown -->\n---\n* 3 < 5 kWh, see <https://example.org> and [the page](https://example.org) &amp; more,\n  on two lines\n\na<br>b"),
        )
        assertEquals(emptyList<NoteBlock>(), ReleaseNotes.parse(""))
        assertEquals(emptyList<String>(), ReleaseNotes.highlights(emptyList()))
    }

    @Test fun markdownPicture() =
        assertEquals(listOf(Paragraph("See"), Picture("$raw/a.png", "Map"), Paragraph("here")), ReleaseNotes.parse("See ![Map]($raw/a.png \"Title\") here"))

    @Test fun onlyPicturesOfTheOwnRepository() {
        assertEquals("$raw/a.png", ReleaseNotes.ownPicture("$raw/a.png"))
        listOf(
            "http://raw.githubusercontent.com/otabbakha/P.Lumen-PL/main/images/a.png",
            "https://raw.githubusercontent.com/someone/else/main/a.png",
            "https://raw.githubusercontent.com/otabbakha/P.Lumen-PL/../../someone/else/a.png",
            "https://raw.githubusercontent.com/otabbakha/P.Lumen-PL-copy/main/a.png",
            "https://raw.githubusercontent.com.example.org/otabbakha/P.Lumen-PL/main/a.png",
            "https://raw.githubusercontent.com@example.org/otabbakha/P.Lumen-PL/main/a.png",
            "https://github.com/user-attachments/assets/1", "images/a.png", "",
        ).forEach { assertNull(it, ReleaseNotes.ownPicture(it)) }
    }
}
