package by.regsales.planning;

import by.regsales.analytics.AnalyticsDtos.Estimate;
import by.regsales.analytics.AnalyticsDtos.PreviewInput;
import by.regsales.analytics.AnalyticsDtos.PublishInput;
import by.regsales.security.AppPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static by.regsales.planning.PlanDtos.*;

@RestController
@RequestMapping("/api/plans")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('MANAGER', 'ANALYST', 'SALES_HEAD')")
public class PlanController {
    private final PlanService plans;
    private final PlanPdf pdf;

    @GetMapping
    public List<Summary> list(@RequestParam(defaultValue = "false") boolean attention,
                              @AuthenticationPrincipal AppPrincipal actor) {
        return plans.list(actor, attention);
    }

    @GetMapping("/results")
    public List<Result> results(@AuthenticationPrincipal AppPrincipal actor) {
        return plans.results(actor);
    }

    @GetMapping("/options")
    @PreAuthorize("hasRole('SALES_HEAD')")
    public List<RegionChoice> options(@AuthenticationPrincipal AppPrincipal actor) {
        return plans.options(actor);
    }

    @GetMapping("/{id}")
    public Detail detail(@PathVariable Long id, @AuthenticationPrincipal AppPrincipal actor) {
        return plans.detail(id, actor);
    }

    @GetMapping(value = "/{id}/pdf", produces = org.springframework.http.MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize("hasRole('SALES_HEAD')")
    public org.springframework.http.ResponseEntity<byte[]> report(@PathVariable Long id,
            @AuthenticationPrincipal AppPrincipal actor) {
        var detail = plans.detail(id, actor);
        if (detail.plan().status() != by.regsales.domain.PlanStatus.APPROVED) {
            throw new by.regsales.common.ApiException(HttpStatus.CONFLICT, "PLAN_STAGE", "Печать доступна только для утверждённого плана");
        }
        return org.springframework.http.ResponseEntity.ok()
                .header("Content-Disposition", "attachment; filename=\"regional-plan-" + id + ".pdf\"")
                .header("Cache-Control", "no-store")
                .body(pdf.render(detail));
    }

    @GetMapping("/{id}/stocks")
    @PreAuthorize("hasRole('MANAGER')")
    public by.regsales.internaldata.InternalDataService.StockSnapshot stocks(@PathVariable Long id,
            @AuthenticationPrincipal AppPrincipal actor) {
        return plans.managerStock(id, actor);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('SALES_HEAD')")
    public Summary create(@Valid @RequestBody Input input, @AuthenticationPrincipal AppPrincipal actor) {
        return plans.create(input, actor);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('SALES_HEAD')")
    public Summary update(@PathVariable Long id, @Valid @RequestBody Input input,
                          @AuthenticationPrincipal AppPrincipal actor) {
        return plans.update(id, input, actor);
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasRole('SALES_HEAD')")
    public Summary cancel(@PathVariable Long id, @RequestParam Long version, @AuthenticationPrincipal AppPrincipal actor) {
        return plans.cancel(id, version, actor);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('SALES_HEAD')")
    public void delete(@PathVariable Long id, @RequestParam Long version, @AuthenticationPrincipal AppPrincipal actor) {
        plans.delete(id, version, actor);
    }

    @PostMapping("/{id}/analysis/preview")
    @PreAuthorize("hasRole('ANALYST')")
    public Estimate previewAnalysis(@PathVariable Long id, @Valid @RequestBody PreviewInput input,
                                    @AuthenticationPrincipal AppPrincipal actor) {
        return plans.previewAnalysis(id, input, actor);
    }

    @PostMapping("/{id}/analysis/sensitivity")
    @PreAuthorize("hasRole('ANALYST')")
    public by.regsales.analytics.WeightSensitivity.Report sensitivity(@PathVariable Long id, @Valid @RequestBody PreviewInput input,
                                                                       @AuthenticationPrincipal AppPrincipal actor) {
        return plans.sensitivity(id, input, actor);
    }

    @PostMapping("/{id}/economics")
    @PreAuthorize("hasAnyRole('SALES_HEAD','MANAGER')")
    public PlanEconomics.Report economics(@PathVariable Long id, @Valid @RequestBody EconomicsInput input,
                                          @AuthenticationPrincipal AppPrincipal actor) {
        return plans.economics(id, input, actor);
    }

    @PutMapping("/{id}/analysis")
    @PreAuthorize("hasRole('ANALYST')")
    public Summary publishAnalysis(@PathVariable Long id, @Valid @RequestBody PublishInput input,
                                   @AuthenticationPrincipal AppPrincipal actor) {
        return plans.publishAnalysis(id, input, actor);
    }

    @PutMapping("/{id}/items")
    @PreAuthorize("hasRole('MANAGER')")
    public Summary items(@PathVariable Long id, @Valid @RequestBody ItemsInput input,
                         @AuthenticationPrincipal AppPrincipal actor) {
        return plans.saveItems(id, input, actor);
    }

    @PostMapping("/{id}/withdraw")
    @PreAuthorize("hasRole('MANAGER')")
    public Summary withdraw(@PathVariable Long id, @RequestParam Long version, @AuthenticationPrincipal AppPrincipal actor) {
        return plans.withdraw(id, version, actor);
    }

    @PostMapping("/{id}/review")
    @PreAuthorize("hasRole('SALES_HEAD')")
    public Summary review(@PathVariable Long id, @Valid @RequestBody ReviewInput input,
                          @AuthenticationPrincipal AppPrincipal actor) {
        return plans.review(id, input, actor);
    }
}
