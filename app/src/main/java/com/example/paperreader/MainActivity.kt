package com.example.paperreader

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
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

    private lateinit var root: LinearLayout
    private lateinit var pdfView: PDFView
    private lateinit var status: TextView
    private lateinit var prefs: android.content.SharedPreferences

    private var currentFile: File? = null
    private var pageCount = 0
    private var currentPage = 0

    private val pickPdf = 41

    private val bookmarks by lazy {
        mutableSetOf<Int>().apply {
            prefs.getStringSet("bookmarks", emptySet())
                ?.mapNotNull { it.toIntOrNull() }
                ?.let(::addAll)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = getSharedPreferences("reader", MODE_PRIVATE)

        PDFBoxResourceLoader.init(applicationContext)

        applyTheme()
        buildUi()

        val saved = prefs.getString("last_path", null)

        if (saved != null && File(saved).exists()) {
            openFile(File(saved), prefs.getInt("last_page", 0))
        }
    }

    private fun applyTheme() {
        AppCompatDelegate.setDefaultNightMode(
            if (prefs.getBoolean("dark", false))
                AppCompatDelegate.MODE_NIGHT_YES
            else
                AppCompatDelegate.MODE_NIGHT_NO
        )
    }

    private fun buildUi() {

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12, 8, 12, 4)
        }

        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        toolbar.addView(button("Open PDF") { choosePdf() })
        toolbar.addView(button("Search") { searchDialog() })
        toolbar.addView(button("Bookmark") { toggleBookmark() })
        toolbar.addView(button("Bookmarks") { showBookmarks() })
        toolbar.addView(button("Dark") { toggleDark() })

        root.addView(toolbar)

        status = TextView(this).apply {
            text = "Open a PDF to start reading"
            textSize = 13f
            setPadding(6, 8, 6, 8)
        }

        root.addView(status)

        pdfView = PDFView(this, null)

        root.addView(
            pdfView,
            LinearLayout.LayoutParams(-1, 0, 1f)
        )

        val bottom = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            orientation = LinearLayout.HORIZONTAL
        }

        bottom.addView(button("◀") {
            jump((currentPage - 1).coerceAtLeast(0))
        })

        bottom.addView(button("Thumbnails") {
            showThumbnails()
        })

        bottom.addView(button("Highlight / Note") {
            addNote()
        })

        
bottom.addView(button("Copy page text") {
    copyPageText()
})

private fun copyPageText() {
    val file = currentFile ?: return toast("Open a PDF first")

    Thread {
        try {
            PDDocument.load(file).use { doc ->
                val pageNumber = (currentPage.toInt() + 1)
                    .coerceIn(1, doc.numberOfPages)

                val stripper = PDFTextStripper().apply {
                    startPage = pageNumber
                    endPage = pageNumber
                }

                val text = stripper.getText(doc)

                runOnUiThread {
                    val clipboard =
                        getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager

                    clipboard.setPrimaryClip(
                        android.content.ClipData.newPlainText("PDF page", text)
                    )

                    toast("Page text copied")
                }
            }
        } catch (e: Exception) {
            runOnUiThread {
                toast("Copy failed: ${e.message}")
            }
        }
    }.start()
}


                val text = stripper.getText(doc)

                runOnUiThread {
                    val clipboard =
                        getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager

                    clipboard.setPrimaryClip(
                        android.content.ClipData.newPlainText("PDF page", text)
                    )

                    toast("Page text copied")
                }
            }
        } catch (e: Exception) {
            runOnUiThread {
                toast("Copy failed: ${e.message}")
            }
        }
    }.start()
}

        })

        bottom.addView(button("▶") {
            jump(
                (currentPage + 1)
                    .coerceAtMost((pageCount - 1).coerceAtLeast(0))
            )
        })

        root.addView(bottom)

        setContentView(root)
    }

    private fun button(label: String, action: () -> Unit) =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 11f
            setPadding(5, 0, 5, 0)
            setOnClickListener { action() }
        }

    private fun choosePdf() {

        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/pdf"
        }

        startActivityForResult(i, pickPdf)
    }

    @Deprecated("Use Activity Result API in production")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == pickPdf && resultCode == Activity.RESULT_OK) {

            data?.data?.let { uri ->

                try {
                    val file = File(
                        cacheDir,
                        "opened_${System.currentTimeMillis()}.pdf"
                    )

                    contentResolver.openInputStream(uri)!!.use { input ->
                        FileOutputStream(file).use { output ->
                            input.copyTo(output)
                        }
                    }

                    openFile(file, 0)

                } catch (e: Exception) {
                    toast("Could not open PDF: ${e.message}")
                }
            }
        }
    }

    private fun openFile(file: File, page: Int) {

        currentFile = file

        pdfView.fromFile(file)
            .defaultPage(page)
            .onPageChange(this)
            .enableSwipe(true)
            .swipeHorizontal(false)
            .enableDoubletap(true)
            .spacing(6)
            .nightMode(prefs.getBoolean("dark", false))
            .onLoad { count ->
                pageCount = count
                currentPage = page.coerceIn(
                    0,
                    (count - 1).coerceAtLeast(0)
                )
                updateStatus()
            }
            .onError {
                toast("PDF rendering failed: ${it.message}")
            }
            .load()

        prefs.edit {
            putString("last_path", file.absolutePath)
        }
    }

    override fun onPageChanged(page: Int, pageCount: Int) {

        currentPage = page
        this.pageCount = pageCount

        prefs.edit {
            putInt("last_page", page)
        }

        updateStatus()
    }

    private fun updateStatus() {
        status.text =
            "${currentFile?.name ?: "No document"}   •   Page ${currentPage + 1} / $pageCount"
    }

    private fun jump(page: Int) {
        if (pageCount > 0) {
            pdfView.jumpTo(page, true)
        }
    }

    private fun toggleBookmark() {

        if (currentFile == null) {
            return toast("Open a PDF first")
        }

        if (!bookmarks.add(currentPage)) {
            bookmarks.remove(currentPage)
        }

        prefs.edit {
            putStringSet(
                "bookmarks",
                bookmarks.map { it.toString() }.toSet()
            )
        }

        toast(
            if (currentPage in bookmarks)
                "Bookmark added"
            else
                "Bookmark removed"
        )
    }

    private fun showBookmarks() {

        if (bookmarks.isEmpty()) {
            return toast("No bookmarks yet")
        }

        val pages = bookmarks.sorted()

        AlertDialogBuilder(
            "Bookmarks",
            pages.map { "Page ${it + 1}" }
        ) { index ->
            jump(pages[index])
        }.show()
    }

    private fun showThumbnails() {

        if (pageCount == 0) {
            return toast("Open a PDF first")
        }

        val choices = (0 until pageCount)
            .map { "Page ${it + 1}" }
            .toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Page thumbnails / page list")
            .setItems(choices) { _, which ->
                jump(which)
            }
            .show()
    }

    private fun searchDialog() {

        if (currentFile == null) {
            return toast("Open a PDF first")
        }

        val input = EditText(this).apply {
            hint = "Search in this PDF"
        }

        AlertDialog.Builder(this)
            .setTitle("Find text")
            .setView(input)
            .setPositiveButton("Search") { _, _ ->
                searchText(input.text.toString())
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun searchText(query: String) {

        if (query.isBlank()) return

        Thread {

            try {

                PDDocument.load(currentFile).use { doc ->

                    val stripper = PDFTextStripper()
                    val hits = mutableListOf<Int>()

                    for (p in 1..doc.numberOfPages) {

                        stripper.startPage = p
                        stripper.endPage = p

                        if (stripper.getText(doc).contains(query, true)) {
                            hits.add(p - 1)
                        }
                    }

                    runOnUiThread {

                        if (hits.isEmpty()) {
                            toast("No matches found")
                        } else {

                            AlertDialog.Builder(this)
                                .setTitle("Matches: ${hits.size} pages")
                                .setItems(
                                    hits.map { "Page ${it + 1}" }
                                        .toTypedArray()
                                ) { _, which ->
                                    jump(hits[which])
                                }
                                .show()
                        }
                    }
                }

            } catch (e: Exception) {

                runOnUiThread {
                    toast("Search failed: ${e.message}")
                }
            }

        }.start()
    }

    private fun addNote() {

        if (currentFile == null) {
            return toast("Open a PDF first")
        }

        val field = EditText(this).apply {
            hint = "Write a note for page ${currentPage + 1}"
        }

        AlertDialog.Builder(this)
            .setTitle("Page annotation")
            .setView(field)
            .setPositiveButton("Save") { _, _ ->

                val key =
                    "note_${currentFile!!.name}_$currentPage"

                prefs.edit {
                    putString(key, field.text.toString())
                }

                toast("Note saved for page ${currentPage + 1}")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun copyPageText() {

        val file = currentFile
            ?: return toast("Open a PDF first")

        Thread {

            try {

                PDDocument.load(file).use { doc ->

                    val stripper = PDFTextStripper().apply {
                        startPage = currentPage + 1
                        endPage = currentPage + 1
                    }

                    val text = stripper.getText(doc)

                    runOnUiThread {

                        val clipboard =
                            getSystemService(CLIPBOARD_SERVICE)
                                as android.content.ClipboardManager

                        clipboard.setPrimaryClip(
                            android.content.ClipData.newPlainText(
                                "PDF page",
                                text
                            )
                        )

                        toast("Page text copied")
                    }
                }

            } catch (e: Exception) {

                runOnUiThread {
                    toast("Copy failed: ${e.message}")
                }
            }

        }.start()
    }

    private fun toggleDark() {

        prefs.edit {
            putBoolean(
                "dark",
                !prefs.getBoolean("dark", false)
            )
        }

        applyTheme()

        currentFile?.let {
            openFile(it, currentPage)
        }
    }

    private fun toast(message: String) {
        Toast.makeText(
            this,
            message,
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun AlertDialogBuilder(
        title: String,
        items: List<String>,
        select: (Int) -> Unit
    ) =
        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(items.toTypedArray()) { _, which ->
                select(which)
            }
}
