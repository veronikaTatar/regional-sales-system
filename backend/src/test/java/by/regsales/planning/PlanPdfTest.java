package by.regsales.planning;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.math.BigDecimal;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class PlanPdfTest {
    PlanDtos.Detail fixture(int lines) throws Exception {
        var mapper = new ObjectMapper().findAndRegisterModules();
        var json = mapper.readTree("""
                {"plan":{"id":7,"version":1,"regionId":1,"regionName":"Витебская область","manager":{"id":1,"name":"Татарчук Вероника Алексеевна"},
                "periodStart":"2026-11-01","periodEnd":"2026-11-30","status":"APPROVED","targetRevenue":"5000.00","plannedRevenue":"5029.00"},
                "budgetLimit":"4000.00","maxDiscountPercent":"5","planningComment":"Сформировать ассортимент для розничных покупателей региона.",
                "approvedBy":"Руководитель отдела сбыта","approvedAt":"2026-10-31T12:00:00Z","reviewComment":"Согласовано",
                "actual":{"from":"2026-11-01","to":"2026-11-30","revenue":"3552.80"},"offers":[]}
                """);
        var rows = new ArrayList<PlanDtos.Item>();
        for (int i=0;i<lines;i++) rows.add(new PlanDtos.Item((long)i,"SP-"+String.format("%03d",i+1),
                i%2==0?"Розетка двойная с заземлением, белая":"Удлинитель на 5 розеток с выключателем, 5 м", "шт.",
                new BigDecimal("14.000"),new BigDecimal("8.10"),new BigDecimal("113.40"),null,null));
        ((com.fasterxml.jackson.databind.node.ObjectNode)json).set("items",mapper.valueToTree(rows));
        return mapper.treeToValue(json, PlanDtos.Detail.class);
    }
    @Test void rendersCyrillicApprovalAndRepeatsTableHeaderAcrossPages() throws Exception {
        var bytes = new PlanPdf().render(fixture(65));
        try(var doc = Loader.loadPDF(bytes)) {
            assertThat(doc.getNumberOfPages()).isGreaterThan(2);
            var text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("Утверждённый региональный план № 7", "01.11.2026 — 30.11.2026", "Витебская область", "Татарчук Вероника", "Утвердил", "Согласовано", "SP-065", "3", "552,80", "70,6 %");
            assertThat(text.split("Товар / артикул",-1).length).isGreaterThan(2);
            assertThat(text).contains("Страница 1 из " + doc.getNumberOfPages());
        }
        Files.write(Path.of("target/approved-plan-preview.pdf"),new PlanPdf().render(fixture(5)));
    }
    @Test void handlesZeroPlannedRevenueAndLongComments() throws Exception {
        var mapper = new ObjectMapper().findAndRegisterModules();
        var json = mapper.valueToTree(fixture(1));
        ((com.fasterxml.jackson.databind.node.ObjectNode)json.get("plan")).put("plannedRevenue","0.00");
        ((com.fasterxml.jackson.databind.node.ObjectNode)json).put("planningComment","Длинное замечание 😀 ".repeat(100));
        try(var doc = Loader.loadPDF(new PlanPdf().render(mapper.treeToValue(json,PlanDtos.Detail.class)))) {
            assertThat(new PDFTextStripper().getText(doc).replaceAll("\\s+", " ")).contains("Не рассчитывается", "Согласовано");
        }
    }
}
