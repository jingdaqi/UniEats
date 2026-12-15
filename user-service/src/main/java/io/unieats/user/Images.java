package io.unieats.user;

import io.unieats.common.Actor;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import javax.imageio.stream.ImageInputStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class Images {
    private final Path directory;

    Images(@Value("${IMAGE_DIR:./.local/images}") String directory) {
        this.directory = Path.of(directory);
    }

    @PostMapping("/api/user/images")
    Map<String, String> upload(@RequestParam MultipartFile file) throws IOException {
        Actor.require("MERCHANT");
        if (file.isEmpty() || file.getSize() > 4 * 1024 * 1024)
            throw invalid();
        Files.createDirectories(directory);
        try (var stream = file.getInputStream(); ImageInputStream input = ImageIO.createImageInputStream(stream)) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext())
                throw invalid();
            var reader = readers.next();
            try {
                reader.setInput(input);
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!Set.of("png", "jpeg").contains(format)
                        || (long) reader.getWidth(0) * reader.getHeight(0) > 8000000)
                    throw invalid();
                String name = UUID.randomUUID() + "." + format;
                var raster = reader.read(0);
                if (!ImageIO.write(raster, format, directory.resolve(name).toFile()))
                    throw invalid();
                return Map.of("url", "/media/" + name);
            } finally {
                reader.dispose();
            }
        }
    }

    @GetMapping("/media/{name}")
    ResponseEntity<Resource> read(@PathVariable String name) {
        if (!name.matches("[0-9a-f-]{36}\\.(png|jpeg)"))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var resource = new FileSystemResource(directory.resolve(name));
        if (!resource.exists())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(java.time.Duration.ofDays(30)).cachePublic())
                .contentType(name.endsWith(".png") ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG).body(resource);
    }

    private ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择 4MB 以内、800 万像素以内的 JPG 或 PNG 图片");
    }
}
