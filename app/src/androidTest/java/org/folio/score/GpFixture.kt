@file:OptIn(kotlin.ExperimentalUnsignedTypes::class, kotlin.contracts.ExperimentalContracts::class)
package org.folio.score

import alphaTab.Settings
import alphaTab.core.ecmaScript.Uint8Array
import alphaTab.importer.ScoreLoader
import alphaTab.exporter.Gp7Exporter
import java.io.File

object GpFixture {
    @JvmStatic fun write(xml:File, target:File) {
        val settings=Settings()
        val score=ScoreLoader.loadScoreFromBytes(Uint8Array(xml.readBytes().asUByteArray()),settings)
        val data=Gp7Exporter().export(score,settings)
        target.writeBytes(data.map { it.toByte() }.toByteArray())
    }
}
