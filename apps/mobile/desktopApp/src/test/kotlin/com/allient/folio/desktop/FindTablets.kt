package com.allient.folio.desktop

fun main() {
    TabletSearch({ println("found $it") }, { println("lost $it") }).use { Thread.sleep(10_000) }
}
