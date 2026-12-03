package ru.itmo.clothesadvisor.fileservice.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import ru.itmo.clothesadvisor.fileservice.application.CreateFile
import ru.itmo.clothesadvisor.fileservice.application.ReadFile
import ru.itmo.clothesadvisor.fileservice.application.port.FileMetadata
import ru.itmo.clothesadvisor.fileservice.application.port.PhotoInspector
import ru.itmo.clothesadvisor.fileservice.application.port.PhotoStorage

@Configuration(proxyBeanMethods = false)
internal class FileUseCaseConfiguration {
    @Bean
    fun createFile(
        files: FileMetadata,
        inspector: PhotoInspector,
        storage: PhotoStorage,
    ): CreateFile = CreateFile(files, inspector, storage)

    @Bean
    fun readFile(files: FileMetadata, storage: PhotoStorage): ReadFile = ReadFile(files, storage)
}
