package com.zirakusa.filem.ui

import com.zirakusa.filem.data.FileItem

/** What the screens ask of the phone (MainActivity does it; tests record it). */
interface Actions {
    fun open(item: FileItem)
    fun share(paths: List<String>)
    /** «Enviar a otro teléfono»: files and whole folders, through Stone Drop. False while picking a file for another app. */
    val canSend: Boolean get() = true
    fun send(paths: List<String>) {}
    /** Opens Arka, where the Modo MCP is turned on. */
    fun openArka()
    /** The app asked for several files: the selection bar gets «Elegir». */
    val pickMany: Boolean get() = false
    fun pick(paths: List<String>) {}
}
