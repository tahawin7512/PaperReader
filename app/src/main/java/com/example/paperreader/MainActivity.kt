
package com.example.paperreader

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit
import com.github.barteksc.pdfviewer.PDFView
import com.github.barteksc.pdfviewer.listener.OnPageChangeListener
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity(), OnPageChangeListener {

    private lateinit var pdfView: PDFView
    private lateinit var status: TextView
    private lateinit var prefs: android.content.SharedPreferences

    private var currentFile: File? = null
    private var currentPage: Int = 0
    private var pageCount: Int = 0

    private val pickPdfRequest = 1001

    private val bookmarks: MutableSet<Int>
        get() {
            val saved = prefs.getStringSet(
                bookmarkKey(),
                emptySet()
            ) ?: emptySet()

            return saved.mapNotNull { it.toIntOrNull() }.toMutableSet()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = getSharedPreferences("paper_reader_settings", MODE_PRIVATE)

        AppCompatDelegate.setDefaultNightMode(
            if (prefs.getBoolean("dark_mode", false)) {
                AppCompatDelegate.MODE_NIGHT_YES
            } else {
                AppCompatDelegate.MODE_NIGHT_NO
            }
        )

        PDFBoxResourceLoader.init(applicationContext)

        buildInterface()

        val savedPath = prefs.getString("last_file", null)

        if (!savedPath.isNullOrBlank()) {
            val savedFile = File(savedPath)

            if (savedFile.exists()) {
                val savedPage = prefs.getInt("last_page", 0)
                openPdf(savedFile, savedPage)
            }
        }
    }

    private fun buildInterface() {

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(8, 8, 8, 8)
        }

        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        toolbar.addView(createButton("Open PDF") {
            choosePdf()
        })

        toolbar.addView(createButton("Search") {
            showSearchDialog()
        })

        toolbar.addView(createButton("Bookmark") {
            toggleBookmark()
        })

        toolbar.addView(createButton("Bookmarks") {
            showBookmarks()
        })

        toolbar.addView(createButton("Dark mode") {
            toggleDarkMode()
        })

        val toolbarScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(toolbar)
        }

        root.addView(
            toolbarScroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        status = TextView(this).apply {
            text = "Open a PDF to start reading"
            textSize = 14f
            setPadding(8, 12, 8, 12)
        }

        root.addView(status)

        pdfView = PDFView(this, null)

        root.addView(
            pdfView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        bottomBar.addView(createButton("Previous") {
            goToPage(currentPage - 1)
        })

        bottomBar.addView(createButton("Pages") {
            showPages()
        })

        bottomBar.addView(createButton("Note") {
            addNote()
        })

        bottomBar.addView(createButton("Copy text") {
            copyPageText()
        })

        bottomBar.addView(createButton("Next") {
            goToPage(currentPage + 1)
        })

        val bottomScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(bottomBar)
        }

        root.addView(
            bottomScroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        setContentView(root)
    }

    private fun createButton(
        title: String,
        action: () -> Unit
    ): Button {

        return Button(this).apply {
            text = title
            isAllCaps = false
            textSize = 11f
            setPadding(6, 4, 6, 4)

            setOnClickListener {
                action()
            }
        }
    }

    private fun choosePdf() {

        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/pdf"
        }

        startActivityForResult(intent, pickPdfRequest)
    }

    @Deprecated("Using Activity Result API is recommended")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (
            requestCode == pickPdfRequest &&
            resultCode == Activity.RESULT_OK
        ) {

            val uri = data?.data ?: return

            try {

                val destination = File(
                    cacheDir,
                    "paper_reader_${System.currentTimeMillis()}.pdf"
                )

                contentResolver.openInputStream(uri)?.use { input ->

                    FileOutputStream(destination).use { output ->
                        input.copyTo(output)
                    }

                } ?: throw Exception("Cannot read selected file")

                openPdf(destination, 0)

            } catch (e: Exception) {

                showToast("Cannot open PDF: ${e.message}")
            }
        }
    }

    private fun openPdf(file: File, page: Int) {

        if (!file.exists()) {
            showToast("PDF file does not exist")
            return
        }

        currentFile = file

        val safePage = page.coerceAtLeast(0)

        pdfView.fromFile(file)
            .defaultPage(safePage)
            .onPageChange(this)
            .enableSwipe(true)
            .swipeHorizontal(false)
            .enableDoubletap(true)
            .spacing(6)
            .nightMode(prefs.getBoolean("dark_mode", false))
            .onLoad { count ->

                pageCount = count

                currentPage = safePage.coerceIn(
                    0,
                    (count - 1).coerceAtLeast(0)
                )

                updateStatus()
            }
            .onError { error ->
                showToast("PDF display error: ${error.message}")
            }
            .load()

        prefs.edit {
            putString("last_file", file.absolutePath)
            putInt("last_page", safePage)
        }
    }

    override fun onPageChanged(
        page: Int,
        pageCount: Int
    ) {

        currentPage = page
        this.pageCount = pageCount

        prefs.edit {
            putInt("last_page", page)
        }

        updateStatus()
    }

    private fun updateStatus() {

        val name = currentFile?.name ?: "No document"

        status.text =
            "$name   |   Page ${currentPage + 1} / $pageCount"
    }

    private fun goToPage(page: Int) {

        if (pageCount <= 0) {
            showToast("Open a PDF first")
            return
        }

        val safePage = page.coerceIn(0, pageCount - 1)

        pdfView.jumpTo(safePage, true)
    }

    private fun bookmarkKey(): String {

        val fileName = currentFile?.absolutePath ?: "default"

        return "bookmarks_${fileName.hashCode()}"
    }

    private fun toggleBookmark() {

        if (currentFile == null) {
            showToast("Open a PDF first")
            return
        }

        val saved = bookmarks

        val message = if (saved.contains(currentPage)) {
            saved.remove(currentPage)
            "Bookmark removed"
        } else {
            saved.add(currentPage)
            "Bookmark added"
        }

        prefs.edit {
            putStringSet(
                bookmarkKey(),
                saved.map { it.toString() }.toSet()
            )
        }

        showToast(message)
    }

    private fun showBookmarks() {

        if (currentFile == null) {
            showToast("Open a PDF first")
            return
        }

        val pages = bookmarks.sorted()

        if (pages.isEmpty()) {
            showToast("No bookmarks yet")
            return
        }

        val labels = pages.map {
            "Page ${it + 1}"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Bookmarks")
            .setItems(labels) { _, position ->
                goToPage(pages[position])
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showPages() {

        if (pageCount <= 0) {
            showToast("Open a PDF first")
            return
        }

        val labels = (0 until pageCount).map {
            "Page ${it + 1}"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Pages")
            .setItems(labels) { _, position ->
                goToPage(position)
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showSearchDialog() {

        if (currentFile == null) {
            showToast("Open a PDF first")
            return
        }

        val input = EditText(this).apply {
            hint = "Enter text to search"
        }

        AlertDialog.Builder(this)
            .setTitle("Search PDF")
            .setView(input)
            .setPositiveButton("Search") { _, _ ->
                searchPdf(input.text.toString())
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun searchPdf(query: String) {

        if (query.isBlank()) {
            showToast("Enter search text")
            return
        }

        val file = currentFile ?: return

        Thread {

            try {

                PDDocument.load(file).use { document ->

                    val stripper = PDFTextStripper()
                    val matches = mutableListOf<Int>()

                    for (page in 1..document.numberOfPages) {

                        stripper.startPage = page
                        stripper.endPage = page

                        val pageText = stripper.getText(document)

                        if (pageText.contains(query, ignoreCase = true)) {
                            matches.add(page - 1)
                        }
                    }

                    runOnUiThread {

                        if (matches.isEmpty()) {

                            showToast("No matches found")

                        } else {

                            val labels = matches.map {
                                "Page ${it + 1}"
                            }.toTypedArray()

                            AlertDialog.Builder(this)
                                .setTitle("${matches.size} matching pages")
                                .setItems(labels) { _, position ->
                                    goToPage(matches[position])
                                }
                                .setNegativeButton("Close", null)
                                .show()
                        }
                    }
                }

            } catch (e: Exception) {

                runOnUiThread {
                    showToast("Search failed: ${e.message}")
                }
            }

        }.start()
    }

    private fun addNote() {

        val file = currentFile

        if (file == null) {
            showToast("Open a PDF first")
            return
        }

        val noteKey =
            "note_${file.absolutePath.hashCode()}_$currentPage"

        val previousNote = prefs.getString(noteKey, "")

        val input = EditText(this).apply {
            hint = "Write your note"
            setText(previousNote)
            minLines = 3
        }

        AlertDialog.Builder(this)
            .setTitle("Note for page ${currentPage + 1}")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->

                prefs.edit {
                    putString(noteKey, input.text.toString())
                }

                showToast("Note saved")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun copyPageText() {

        val file = currentFile

        if (file == null) {
            showToast("Open a PDF first")
            return
        }

        val selectedPage = currentPage + 1

        Thread {

            try {

                PDDocument.load(file).use { document ->

                    if (selectedPage > document.numberOfPages) {
                        throw Exception("Invalid page number")
                    }

                    val stripper = PDFTextStripper().apply {
                        startPage = selectedPage
                        endPage = selectedPage
                    }

                    val extractedText = stripper.getText(document)

                    runOnUiThread {

                        val clipboard =
                            getSystemService(CLIPBOARD_SERVICE) as ClipboardManager

                        val clip = ClipData.newPlainText(
                            "PDF page ${selectedPage}",
                            extractedText
                        )

                        clipboard.setPrimaryClip(clip)

                        showToast("Page text copied")
                    }
                }

            } catch (e: Exception) {

                runOnUiThread {
                    showToast("Copy failed: ${e.message}")
                }
            }

        }.start()
    }

    private fun toggleDarkMode() {

        val newValue = !prefs.getBoolean("dark_mode", false)

        prefs.edit {
            putBoolean("dark_mode", newValue)
        }

        AppCompatDelegate.setDefaultNightMode(
            if (newValue) {
                AppCompatDelegate.MODE_NIGHT_YES
            } else {
                AppCompatDelegate.MODE_NIGHT_NO
            }
        )
    }

    private fun showToast(message: String) {

        Toast.makeText(
            this,
            message,
            Toast.LENGTH_SHORT
        ).show()
    }
}
