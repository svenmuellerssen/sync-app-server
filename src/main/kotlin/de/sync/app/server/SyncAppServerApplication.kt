package de.sync.app.server

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cache.annotation.EnableCaching

@EnableCaching
@SpringBootApplication
class SyncAppServerApplication

fun main(args: Array<String>) {
	runApplication<SyncAppServerApplication>(*args)
}
