package com.dragonxash.asciiconverter.desktop

import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import javax.swing.JFileChooser

/** AWT 文件对话框封装：单开、单存、多选。 */
object FilePickers {

    fun open(title: String, vararg ext: String): File? {
        val d = FileDialog(null as Frame?, title, FileDialog.LOAD)
        if (ext.isNotEmpty()) d.filenameFilter = FileDialogFilter(ext.toSet())
        d.isVisible = true
        val f = d.file ?: return null
        return File(d.directory, f)
    }

    fun openMultiple(title: String, vararg ext: String): List<File> {
        val d = FileDialog(null as Frame?, title, FileDialog.LOAD)
        d.isMultipleMode = true
        if (ext.isNotEmpty()) d.filenameFilter = FileDialogFilter(ext.toSet())
        d.isVisible = true
        return d.files?.toList() ?: emptyList()
    }

    fun save(title: String, suggested: String, vararg ext: String): File? {
        val d = FileDialog(null as Frame?, title, FileDialog.SAVE)
        d.file = suggested
        if (ext.isNotEmpty()) d.filenameFilter = FileDialogFilter(ext.toSet())
        d.isVisible = true
        val f = d.file ?: return null
        return File(d.directory, f)
    }

    /** 选一个目录（批量导出目标）。 */
    fun directory(title: String): File? {
        val chooser = JFileChooser()
        chooser.dialogTitle = title
        chooser.fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        chooser.isAcceptAllFileFilterUsed = false
        return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    }

    private class FileDialogFilter(private val exts: Set<String>) : java.io.FilenameFilter {
        override fun accept(dir: File?, name: String): Boolean {
            if (name == ".." || name == ".") return true
            return exts.any { name.lowercase().endsWith(it.lowercase()) }
        }
    }
}
