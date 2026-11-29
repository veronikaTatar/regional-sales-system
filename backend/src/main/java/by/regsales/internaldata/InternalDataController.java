package by.regsales.internaldata;

import by.regsales.security.AppPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController @RequestMapping("/api/internal-data") @RequiredArgsConstructor @PreAuthorize("hasRole('ADMIN')")
public class InternalDataController {
    private final InternalDataService service;
    private final InternalDataWorkbook workbook;
    @GetMapping public InternalDataService.Overview overview(@AuthenticationPrincipal AppPrincipal actor) { return service.overview(actor); }
    @PostMapping(value = "/costs/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public InternalDataService.ImportResult costs(@RequestPart("file") MultipartFile file, @AuthenticationPrincipal AppPrincipal actor) { return service.importCosts(file, actor); }
    @PostMapping(value = "/stocks/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public InternalDataService.ImportResult stocks(@RequestPart("file") MultipartFile file, @AuthenticationPrincipal AppPrincipal actor) { return service.importStocks(file, actor); }
    @GetMapping("/{kind:costs|stocks}/template")
    public ResponseEntity<byte[]> template(@PathVariable String kind) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + (kind.equals("costs") ? "product_costs" : "stock_balances") + ".xlsx\"")
                .body(workbook.template(kind.equals("costs")));
    }
}
