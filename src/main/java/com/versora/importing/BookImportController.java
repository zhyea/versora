package com.versora.importing;

import com.versora.common.ApiResponse;
import com.versora.importing.dto.ImportPreviewDto;
import com.versora.importing.dto.ImportResultDto;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/import")
public class BookImportController {

    private final BookImportService bookImportService;

    public BookImportController(BookImportService bookImportService) {
        this.bookImportService = bookImportService;
    }

    @PostMapping(value = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<ImportPreviewDto> preview(@RequestPart("file") MultipartFile file,
                                                 @RequestParam(required = false) Integer maxChars,
                                                 @RequestParam(required = false) String pattern) {
        return ApiResponse.ok(bookImportService.preview(file, maxChars, pattern));
    }

    @PostMapping(value = "/commit", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<ImportResultDto> commit(@RequestPart("file") MultipartFile file,
                                               @RequestParam(required = false) String title,
                                               @RequestParam(required = false) String author,
                                               @RequestParam(required = false) String genre,
                                               @RequestParam(required = false) Integer maxChars,
                                               @RequestParam(required = false) String pattern) {
        return ApiResponse.ok(bookImportService.commit(file, title, author, genre, maxChars, pattern));
    }
}
