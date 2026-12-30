package dev.eswaresh.portfolio;

import java.io.IOException;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ResumeController {
    private static final String FILENAME = "Eswaresh-Karnati-Resume.pdf";
    private final Resource resume = new ClassPathResource("static/" + FILENAME);

    @GetMapping("/" + FILENAME)
    ResponseEntity<Resource> document(@RequestParam(name = "download", defaultValue = "0") String download)
            throws IOException {
        if (!resume.exists()) return ResponseEntity.notFound().build();
        var response = ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(resume.contentLength());
        if ("1".equals(download)) {
            response.header(HttpHeaders.CONTENT_DISPOSITION,
                    ContentDisposition.attachment().filename(FILENAME).build().toString());
        }
        return response.body(resume);
    }
}
