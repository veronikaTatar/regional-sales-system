package by.regsales.planning;

import by.regsales.domain.AppUser;
import by.regsales.domain.PlanItem;
import by.regsales.domain.Product;
import by.regsales.domain.ProductPrice;
import by.regsales.domain.Region;
import by.regsales.domain.RegionAssignment;
import by.regsales.domain.Role;
import by.regsales.domain.RoleCode;
import by.regsales.domain.Shipment;
import by.regsales.domain.StatisticalIndicator;
import by.regsales.repository.AnalyticalRecommendationRepository;
import by.regsales.repository.AppUserRepository;
import by.regsales.repository.PlanItemRepository;
import by.regsales.repository.ProductPriceRepository;
import by.regsales.repository.ProductRepository;
import by.regsales.repository.PurchasingPowerCalculationRepository;
import by.regsales.repository.RegionAssignmentRepository;
import by.regsales.repository.RegionRepository;
import by.regsales.repository.RegionalPlanRepository;
import by.regsales.repository.RoleRepository;
import by.regsales.repository.ShipmentRepository;
import by.regsales.repository.RegionalStatisticRepository;
import by.regsales.repository.StatisticalIndicatorRepository;
import by.regsales.repository.StatisticsImportRepository;
import by.regsales.security.AppPrincipal;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PlanWorkflowIntegrationTest {
    private static final String PATH = "/api/plans";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired RegionalPlanRepository plans;
    @Autowired PlanItemRepository planItems;
    @Autowired AppUserRepository users;
    @Autowired RoleRepository roles;
    @Autowired RegionRepository regions;
    @Autowired RegionAssignmentRepository assignments;
    @Autowired ProductRepository products;
    @Autowired ProductPriceRepository prices;
    @Autowired ShipmentRepository shipments;
    @Autowired AnalyticalRecommendationRepository recommendations;
    @Autowired PurchasingPowerCalculationRepository calculations;
    @Autowired RegionalStatisticRepository regionalStatistics;
    @Autowired StatisticsImportRepository statisticsImports;
    @Autowired StatisticalIndicatorRepository indicators;
    @Autowired PlanService workflow;
    @Autowired by.regsales.internaldata.InternalDataService internalData;
    @Autowired by.regsales.repository.InternalDataImportRepository internalImports;
    @Autowired by.regsales.repository.ProductCostRepository costs;
    @Autowired by.regsales.repository.StockBalanceRepository stocks;

    @BeforeEach void controlledAnnualFixture() {
        // Controlled inputs for workflow tests; never a production fallback.
        for (String code : List.of("BY-BR", "BY-VI", "BY-HO", "BY-HR", "BY-MI", "BY-MA", "BY-HM")) region(code);
        var actor = account(RoleCode.ANALYST);
        var record = new by.regsales.domain.StatisticsImport(); record.setFileName("controlled-test-fixture.xlsx");
        record.setSourceName("Белстат"); record.setImportedByUser(actor); record.setRowsTotal(21); record.setRowsAccepted(21);
        record.setStatus(by.regsales.domain.ImportStatus.COMPLETED); statisticsImports.saveAndFlush(record);
        var inputs = new by.regsales.analytics.TrainingStatistics(regions).read(LocalDate.of(2026,1,1), LocalDate.of(2026,1,31));
        for (var input : inputs.regions()) {
            var values = Map.of("ANNUAL_AVERAGE_SALARY", input.averageSalary(), "ANNUAL_RETAIL_TURNOVER",
                    input.retailPerCapita().multiply(BigDecimal.valueOf(input.population())), "POPULATION", BigDecimal.valueOf(input.population()));
            for (var entry : values.entrySet()) {
                var indicator = indicators.findByCode(entry.getKey()).orElseGet(() -> {
                    var item = new StatisticalIndicator(); item.setCode(entry.getKey()); item.setName(entry.getKey()); item.setUnit("test"); item.setPeriodicity("YEAR"); return indicators.saveAndFlush(item);
                });
                var row = new by.regsales.domain.RegionalStatistic(); row.setRegion(regions.findById(input.regionId()).orElseThrow());
                row.setIndicator(indicator); row.setPeriodStart(LocalDate.of(2025,1,1)); row.setPeriodEnd(LocalDate.of(2025,12,31));
                row.setValue(entry.getValue()); row.setStatisticsImport(record); regionalStatistics.saveAndFlush(row);
            }
        }
    }

    @AfterEach void cleanPlanData() {
        internalImports.deleteAllInBatch();
        costs.deleteAllInBatch();
        stocks.deleteAllInBatch();
        planItems.deleteAllInBatch();
        plans.deleteAllInBatch();
        recommendations.deleteAllInBatch();
        calculations.deleteAllInBatch();
        prices.deleteAllInBatch();
        shipments.deleteAllInBatch();
        regionalStatistics.deleteAllInBatch();
        statisticsImports.deleteAllInBatch();
    }

    @Test void analysisWithoutShipmentsStillReachesManagerAndPlanItemsDoNotCreateShipments() throws Exception {
        var head = as(account(RoleCode.SALES_HEAD));
        var analyst = as(account(RoleCode.ANALYST));
        var region = region("BY-HM");
        var responsible = account(RoleCode.MANAGER);
        assign(responsible, region);
        var manager = as(responsible);
        var parameters = parameters(region);
        parameters.put("managerId", responsible.getId());
        parameters.put("requestAnalysis", true);
        var created = read(write(post(PATH), head, parameters).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("AWAITING_ANALYSIS"))
                .andExpect(jsonPath("$.sentToManagerAt").doesNotExist()));
        var path = PATH + "/" + created.get("id").asLong();
        var weights = Map.of("salary", 40, "retail", 40, "population", 20);
        write(post(path + "/analysis/preview"), analyst, Map.of("version", version(created), "weights", weights))
                .andExpect(status().isOk());
        var count = calculations.count();
        var scenarioBody = Map.of("version", version(created), "weights", weights);
        write(post(path + "/analysis/sensitivity"), analyst, scenarioBody).andExpect(status().isOk())
                .andExpect(jsonPath("$.scenarios.length()").value(4))
                .andExpect(jsonPath("$.source").value("BELSTAT"));
        write(post(path + "/analysis/sensitivity"), manager, scenarioBody).andExpect(status().isForbidden());
        write(post(path + "/analysis/sensitivity"), analyst, Map.of("version", version(created),
                "weights", Map.of("salary",-1,"retail",81,"population",20))).andExpect(status().isBadRequest());
        assertThat(calculations.count()).isEqualTo(count);
        mvc.perform(get(path).with(manager)).andExpect(status().isNotFound());
        var recommended = read(write(put(path + "/analysis"), analyst, Map.of("version", version(created),
                "weights", weights, "recommendationText", "Истории отгрузок нет. Объём уточнить по заявкам покупателей."))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS")));
        mvc.perform(get(path).with(manager)).andExpect(status().isOk())
                .andExpect(jsonPath("$.canEditItems").value(true))
                .andExpect(jsonPath("$.salesSubmission.shipmentCount").value(0));
        var before = shipments.count();
        var line = Map.of("productId", product().getId(), "plannedQuantity", "10", "plannedUnitPrice", "60.00");
        var evaluation = Map.of("version",version(recommended), "items",List.of(line));
        write(post(path + "/economics"), manager, evaluation).andExpect(status().isOk())
                .andExpect(jsonPath("$.positions[0].values.gross").value("590.00"));
        write(post(path + "/economics"), analyst, evaluation).andExpect(status().isForbidden());
        assertThat(planItems.count()).isZero();
        write(put(path + "/items"), manager, Map.of("version", version(recommended), "items", List.of(line), "submit", true))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_REVIEW"));
        var submitted = read(mvc.perform(get(path).with(head)).andExpect(status().isOk())).get("plan");
        write(post(path + "/economics"), head, Map.of("version",version(submitted))).andExpect(status().isOk())
                .andExpect(jsonPath("$.scenarios[2].values.gross").value("590.00"));
        write(post(path + "/review"), head, Map.of("version", version(submitted), "decision", "APPROVE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));
        assertThat(shipments.count()).isEqualTo(before);
    }

    @Test void abcUsesOnlyRegionalHistoryAndPublishesAnImmutableOptionalSnapshot() throws Exception {
        var analyst = as(account(RoleCode.ANALYST));
        var head = as(account(RoleCode.SALES_HEAD));
        var manager = account(RoleCode.MANAGER);
        var region = region("BY-HM");
        assign(manager, region);
        var product = product();
        shipment(manager, region, product, "2025-10-01", "2", "5");
        shipment(manager, region, product, "2025-12-31", "3", "5");
        shipment(manager, region, product, "2026-01-01", "50", "5");
        shipment(manager, region(), product, "2025-11-20", "90", "5");
        var query = "/api/analytics/abc?regionId=" + region.getId() + "&from=2025-10-01&to=2025-12-31";
        mvc.perform(get(query).with(analyst)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(25));
        mvc.perform(get(query).with(head)).andExpect(status().isOk());
        mvc.perform(get(query).with(as(manager))).andExpect(status().isForbidden());

        var parameters = parameters(region);
        parameters.put("requestAnalysis", true);
        parameters.put("managerId", manager.getId());
        var created = read(write(post(PATH), head, parameters).andExpect(status().isCreated()));
        var path = PATH + "/" + created.get("id").asLong();
        var body = new HashMap<String, Object>();
        body.put("version", version(created));
        body.put("weights", Map.of("salary",40,"retail",40,"population",20));
        body.put("recommendationText", "Рассмотреть товары класса A.");
        body.put("abcPeriod", Map.of("from","2025-10-01","to","2026-01-01"));
        write(put(path + "/analysis"), analyst, body).andExpect(status().isUnprocessableEntity());
        body.put("abcPeriod", Map.of("from","2025-10-01","to","2025-12-31"));
        write(put(path + "/analysis"), analyst, body).andExpect(status().isOk());
        shipment(manager, region, product, "2025-12-31", "50", "5");
        mvc.perform(get(path).with(as(manager))).andExpect(status().isOk())
                .andExpect(jsonPath("$.recommendation.abc.total").value(25))
                .andExpect(jsonPath("$.recommendation.abc.rows[0].grade").value("A"));
        var current = read(mvc.perform(get(path).with(head)).andExpect(status().isOk())).get("plan");
        var input = Map.of("version",version(current), "items",List.of(Map.of("productId",product.getId(),
                "plannedQuantity","100", "plannedUnitPrice","9.10")));
        write(post(path + "/economics"), as(manager), input).andExpect(status().isOk())
                .andExpect(jsonPath("$.scenarios[2].values.gross").value("810.00"));
        var submit = new HashMap<String,Object>(input);
        submit.put("submit",true);
        var ready = read(write(put(path + "/items"), as(manager), submit).andExpect(status().isOk()));
        write(post(path + "/review"), head, Map.of("version",version(ready),"decision","APPROVE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));
        mvc.perform(get(path).with(head)).andExpect(status().isOk())
                .andExpect(jsonPath("$.actual.revenue").value("250.00"))
                .andExpect(jsonPath("$.recommendation.abc.total").value(25));

    }

    @Test void oldSalesWaitingPlansMoveToAnalystWithoutSalesOrManagerAccess() throws Exception {
        var head = as(account(RoleCode.SALES_HEAD));
        var analyst = as(account(RoleCode.ANALYST));
        var region = region("BY-HM");
        var responsible = account(RoleCode.MANAGER);
        assign(responsible, region);
        var parameters = parameters(region);
        parameters.put("managerId", responsible.getId());
        var created = read(write(post(PATH), head, parameters).andExpect(status().isCreated()));
        var plan = plans.findById(created.get("id").asLong()).orElseThrow();
        plan.setStatus(by.regsales.domain.PlanStatus.SALES_REVISION);
        plan.setSentToManagerAt(java.time.Instant.now());
        plan.setValidationNote("Отгрузок нет");
        plans.saveAndFlush(plan);
        mvc.perform(get(PATH).with(as(responsible))).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        workflow.resumeWaitingPlansOnStartup();
        var path = PATH + "/" + plan.getId();
        mvc.perform(get(path).with(analyst)).andExpect(status().isOk())
                .andExpect(jsonPath("$.plan.status").value("AWAITING_ANALYSIS"))
                .andExpect(jsonPath("$.plan.validationNote").doesNotExist())
                .andExpect(jsonPath("$.canAnalyze").value(true));
        mvc.perform(get(path).with(as(responsible))).andExpect(status().isNotFound());
    }

    @Test void headSendsOnlyToAnalystThenAnalystPassesProjectToManager() throws Exception {
        var head = as(account(RoleCode.SALES_HEAD));
        var analyst = as(account(RoleCode.ANALYST));
        var region = region("BY-HM");
        region("BY-MA");
        var responsible = account(RoleCode.MANAGER);
        var assignment = assign(responsible, region);
        var manager = as(responsible);
        var colleague = assign(account(RoleCode.MANAGER), region);
        var otherManager = as(colleague.getManager());
        var product = product();
        var currentPrice = product();
        var history = new ProductPrice();
        history.setProduct(product);
        history.setValidFrom(LocalDate.parse("2026-01-01"));
        history.setValidTo(LocalDate.parse("2026-03-31"));
        history.setPriceListCode("PL-2026-Q1");
        history.setUnitPrice(new BigDecimal("4.21"));
        prices.saveAndFlush(history);
        shipment(responsible, region, product, "2026-02-14", "2.5", "4.10");
        shipment(responsible, region(), product, "2025-12-31", "99", "4.10");

        var parameters = parameters(region);
        var draft = read(write(post(PATH), head, parameters).andExpect(status().isCreated())
                .andExpect(jsonPath("$.targetRevenue").value("600.00"))
                .andExpect(jsonPath("$.status").value("DRAFT")));
        var path = PATH + "/" + draft.get("id").asLong();
        mvc.perform(get(path).with(manager)).andExpect(status().isNotFound());
        mvc.perform(get(path).with(analyst)).andExpect(status().isNotFound());

        parameters.put("version", version(draft));
        parameters.put("requestAnalysis", true);
        write(put(path), head, parameters).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.managerId").exists());
        parameters.put("managerId", responsible.getId());
        var assigned = read(write(put(path), head, parameters).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AWAITING_ANALYSIS"))
                .andExpect(jsonPath("$.sentToManagerAt").doesNotExist()));
        mvc.perform(get(path).with(manager)).andExpect(status().isNotFound());
        mvc.perform(get(path).with(otherManager)).andExpect(status().isNotFound());
        mvc.perform(get(PATH).with(manager)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(PATH).param("attention", "true").with(manager)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(path).with(analyst)).andExpect(status().isOk())
                .andExpect(jsonPath("$.canAnalyze").value(true))
                .andExpect(jsonPath("$.salesSubmission.shipmentCount").value(0));
        mvc.perform(get(PATH).param("attention", "true").with(analyst)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(draft.get("id").asLong()));
        write(put(path + "/items"), manager, Map.of("version", version(assigned), "items", List.of()))
                .andExpect(status().isNotFound());
        write(post(path + "/review"), head, Map.of("version", version(assigned), "decision", "APPROVE"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_STAGE"));
        write(post("/api/shipments"), manager, Map.of("regionId", region.getId(), "productId", product.getId(),
                "shipmentDate", "2025-12-31", "quantity", 3, "unitPrice", "4.10"))
                .andExpect(status().isCreated());
        var recorded = read(mvc.perform(get(path).with(analyst)).andExpect(status().isOk())
                .andExpect(jsonPath("$.plan.status").value("AWAITING_ANALYSIS"))
                .andExpect(jsonPath("$.canAnalyze").value(true))
                .andExpect(jsonPath("$.salesSubmission.shipmentCount").value(1))
                .andExpect(jsonPath("$.salesSubmission.period.revenue").value("12.30"))).get("plan");

        var statistics = get("/api/analytics/statistics").param("periodStart", "2026-01-01").param("periodEnd", "2026-03-31");
        mvc.perform(statistics.with(analyst)).andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("BELSTAT")).andExpect(jsonPath("$.regions[*].regionCode", hasItem("BY-HM")));
        var weights = Map.of("salary", 100, "retail", 0, "population", 0);
        var preview = path + "/analysis/preview";
        write(post(preview), head, Map.of("version", version(recorded), "weights", weights)).andExpect(status().isForbidden());
        write(post(preview), analyst, Map.of("version", version(recorded), "weights", Map.of("salary", 99, "retail", 0, "population", 0)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.weights").exists());
        write(post(preview), analyst, Map.of("version", version(recorded), "weights", weights)).andExpect(status().isOk())
                .andExpect(jsonPath("$.calculation.ranking[*].indicators.regionCode", hasItem("BY-HM")))
                .andExpect(jsonPath("$.priceAdjustmentPercent").value(5.0));

        var conclusion = Map.of("version", version(recorded), "weights", weights, "recommendationText", "Увеличить план по розеткам");
        write(put(path + "/analysis"), manager, conclusion).andExpect(status().isForbidden());
        write(put(path + "/analysis"), analyst, Map.of("version", version(recorded), "weights", weights, "recommendationText", " "))
                .andExpect(status().isBadRequest());
        assignment.setEndDate(LocalDate.now(ZoneId.of("Europe/Minsk")).minusDays(1));
        assignments.saveAndFlush(assignment);
        write(put(path + "/analysis"), analyst, conclusion).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MANAGER_UNAVAILABLE"));
        assignment.setEndDate(null);
        assignments.saveAndFlush(assignment);

        var recommended = read(write(put(path + "/analysis"), analyst, conclusion).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.sentToManagerAt").isNotEmpty()));
        write(put(path + "/analysis"), analyst, conclusion).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLAN_CHANGED"));
        mvc.perform(get(PATH).param("attention", "true").with(analyst)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get("/api/analytics/recommendations/" + draft.get("id").asLong()).with(head)).andExpect(status().isOk())
                .andExpect(jsonPath("$.calculation.weights.salary").value(100))
                .andExpect(jsonPath("$.recommendation.publication.source").value("BELSTAT"));
        mvc.perform(get(path).with(otherManager)).andExpect(status().isNotFound());
        mvc.perform(get(PATH).param("attention", "true").with(head)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(PATH).param("attention", "true").with(manager)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(draft.get("id").asLong()));
        mvc.perform(get(path).with(head)).andExpect(status().isOk())
                .andExpect(jsonPath("$.canEditItems").value(false));
        mvc.perform(get(path).with(manager)).andExpect(status().isOk())
                .andExpect(jsonPath("$.canEditItems").value(true))
                .andExpect(jsonPath("$.previous.from").value("2025-10-01"))
                .andExpect(jsonPath("$.previous.revenue").value("12.30"))
                .andExpect(jsonPath("$.recommendation.publication.text").value("Увеличить план по розеткам"))
                .andExpect(jsonPath("$.offers[?(@.productId == " + product.getId() + ")].unitPrice", hasItem("4.21")))
                .andExpect(jsonPath("$.offers[?(@.productId == " + product.getId() + ")].suggestedUnitPrice", hasItem("4.42")))
                .andExpect(jsonPath("$.offers[?(@.productId == " + currentPrice.getId() + ")].unitPrice", hasItem("9.10")));

        var line = Map.of("productId", product.getId(), "plannedQuantity", "2.5", "plannedUnitPrice", "4.21");
        write(put(path + "/items"), head, Map.of("version", version(recommended), "items", List.of(line)))
                .andExpect(status().isForbidden());
        write(put(path + "/items"), otherManager, Map.of("version", version(recommended), "items", List.of(line)))
                .andExpect(status().isNotFound());
        var saved = read(write(put(path + "/items"), manager,
                Map.of("version", version(recommended), "items", List.of(line))).andExpect(status().isOk())
                .andExpect(jsonPath("$.plannedRevenue").value("10.53")));
        write(put(path + "/items"), manager, Map.of("version", version(recommended), "items", List.of()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_CHANGED"));
        write(put(path + "/items"), manager, Map.of("version", version(saved), "items", List.of(line, line)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors['items[1].productId']").exists());
        var invalidLine = Map.of("productId", product.getId(), "plannedUnitPrice", "-1");
        var needsCorrection = read(write(put(path + "/items"), manager,
                Map.of("version", version(saved), "items", List.of(invalidLine), "submit", true)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NEEDS_CORRECTION"))
                .andExpect(jsonPath("$.validationNote", containsString("Укажите количество")))
                .andExpect(jsonPath("$.validationNote", containsString("Цена должна быть неотрицательной"))));
        mvc.perform(get(PATH).with(head)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("NEEDS_CORRECTION"));
        mvc.perform(get(path).with(head)).andExpect(status().isOk())
                .andExpect(jsonPath("$.plan.validationNote", containsString("Укажите количество")))
                .andExpect(jsonPath("$.items[0].plannedAmount").value("10.53"));
        var corrected = read(write(put(path + "/items"), manager,
                Map.of("version", version(needsCorrection), "items", List.of(line))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS")).andExpect(jsonPath("$.validationNote").doesNotExist()));
        var firstSubmission = read(write(put(path + "/items"), manager,
                Map.of("version", version(corrected), "items", List.of(line), "submit", true)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_REVIEW")));
        mvc.perform(get(path).with(manager)).andExpect(status().isOk())
                .andExpect(jsonPath("$.canWithdraw").value(true)).andExpect(jsonPath("$.canEditItems").value(false))
                .andExpect(jsonPath("$.planningCheck", containsString("Выручка ниже цели")))
                .andExpect(jsonPath("$.planningCheck", containsString("Предельная скидка соблюдена")))
                .andExpect(jsonPath("$.planningCheck", containsString("себестоимости")));
        mvc.perform(post(path + "/withdraw").param("version", Long.toString(version(firstSubmission))).with(head).with(csrf()))
                .andExpect(status().isForbidden());
        var withdrawn = read(mvc.perform(post(path + "/withdraw").param("version", Long.toString(version(firstSubmission))).with(manager).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.plannedRevenue").value("10.53")));
        mvc.perform(get(path).with(manager)).andExpect(status().isOk())
                .andExpect(jsonPath("$.canEditItems").value(true)).andExpect(jsonPath("$.canWithdraw").value(false))
                .andExpect(jsonPath("$.items[0].plannedUnitPrice").value("4.21"))
                .andExpect(jsonPath("$.recommendation.publication.text").value("Увеличить план по розеткам"));
        write(post(path + "/review"), head, Map.of("version", version(firstSubmission), "decision", "APPROVE"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_CHANGED"));
        var submitted = read(write(put(path + "/items"), manager,
                Map.of("version", version(withdrawn), "items", List.of(line), "submit", true)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_REVIEW")));

        var review = Map.of("version", version(submitted), "decision", "RETURN", "reviewComment", "Уточните количество");
        write(post(path + "/review"), manager, review).andExpect(status().isForbidden());
        write(post(path + "/review"), head, Map.of("version", version(submitted), "decision", "RETURN"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.reviewComment").exists());
        var returned = read(write(post(path + "/review"), head, review).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVISION")));
        mvc.perform(get(path).with(manager)).andExpect(status().isOk())
                .andExpect(jsonPath("$.reviewComment").value("Уточните количество"))
                .andExpect(jsonPath("$.canEditItems").value(true))
                .andExpect(jsonPath("$.canSubmitSales").value(false));
        mvc.perform(get(PATH).param("attention", "true").with(analyst)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        var revisedLine = Map.of("productId", product.getId(), "plannedQuantity", "3", "plannedUnitPrice", "4.21");
        var revised = read(write(put(path + "/items"), manager,
                Map.of("version", version(returned), "items", List.of(revisedLine), "submit", true)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_REVIEW")));
        var analysisReturned = read(write(post(path + "/review"), head, Map.of("version", version(revised),
                "decision", "RETURN_ANALYSIS", "reviewComment", "Уточните расчёт")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AWAITING_ANALYSIS")));
        mvc.perform(get(path).with(manager)).andExpect(status().isOk()).andExpect(jsonPath("$.canEditItems").value(false));
        var freshRecommendation = read(write(put(path + "/analysis"), analyst, Map.of("version", version(analysisReturned),
                "weights", weights, "recommendationText", "Рекомендация обновлена")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.plannedRevenue").value("12.63")));
        var ready = read(write(put(path + "/items"), manager,
                Map.of("version", version(freshRecommendation), "items", List.of(revisedLine), "submit", true)).andExpect(status().isOk()));
        for (var approval : List.of(Map.of("version", version(ready), "decision", "APPROVE"),
                Map.of("version", version(ready), "decision", "APPROVE", "reviewComment", "   "))) {
            write(post(path + "/review"), head, approval).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors.reviewComment").exists());
        }
        mvc.perform(get(path + "/pdf").with(head)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLAN_STAGE"));
        var reason = "Объём ограничен подтверждённым спросом";
        var approved = read(write(post(path + "/review"), head, Map.of("version", version(ready),
                "decision", "APPROVE", "reviewComment", reason))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED")));
        var pdfResponse = mvc.perform(get(path + "/pdf").with(head)).andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"regional-plan-" + approved.get("id").asLong() + ".pdf\""))
                .andReturn().getResponse();
        try (var document = org.apache.pdfbox.Loader.loadPDF(pdfResponse.getContentAsByteArray())) {
            assertThat(new org.apache.pdfbox.text.PDFTextStripper().getText(document))
                    .contains("Утверждённый региональный план", "12,63", "10,25", reason);
        }
        for (var forbidden : List.of(manager, analyst, as(account(RoleCode.ADMIN)))) {
            mvc.perform(get(path + "/pdf").with(forbidden)).andExpect(status().isForbidden());
        }
        mvc.perform(get(path + "/pdf")).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH + "/9223372036854775807/pdf").with(head)).andExpect(status().isNotFound());
        mvc.perform(get(path).with(manager)).andExpect(status().isOk())
                .andExpect(jsonPath("$.canEditItems").value(false)).andExpect(jsonPath("$.approvedAt").isNotEmpty())
                .andExpect(jsonPath("$.actual.revenue").value("10.25"))
                .andExpect(jsonPath("$.reviewComment").value(reason))
                .andExpect(jsonPath("$.items[0].plannedAmount").value("12.63"));
        mvc.perform(get(PATH).param("attention", "true").with(manager)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("APPROVED"));
        mvc.perform(get(PATH + "/results").with(analyst)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].actualRevenue").value("10.25"));
        mvc.perform(get(PATH + "/results").with(otherManager)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        write(put(path + "/items"), manager, Map.of("version", version(approved), "items", List.of(line)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_STAGE"));
        mvc.perform(post(path + "/withdraw").param("version", Long.toString(version(approved))).with(manager).with(csrf()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_STAGE"));
        parameters.put("version", version(approved));
        write(put(path), head, parameters).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_STAGE"));
        mvc.perform(delete(path).param("version", Long.toString(version(approved))).with(head).with(csrf()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_STAGE"));
        mvc.perform(post(path + "/cancel").param("version", Long.toString(version(approved))).with(head).with(csrf()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_STAGE"));

        assignment.setEndDate(LocalDate.now(ZoneId.of("Europe/Minsk")).minusDays(1));
        assignments.saveAndFlush(assignment);
        mvc.perform(get(PATH).with(manager)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(path).with(manager)).andExpect(status().isForbidden());
    }

    @Test void restrictsPlanningRolesAndRejectsDuplicateRegionsAndPeriods() throws Exception {
        var head = as(account(RoleCode.SALES_HEAD));
        var parameters = parameters(region());
        mvc.perform(get(PATH).with(as(account(RoleCode.ADMIN)))).andExpect(status().isForbidden());
        write(post(PATH), as(account(RoleCode.MANAGER)), parameters).andExpect(status().isForbidden());
        var created = read(write(post(PATH), head, parameters).andExpect(status().isCreated()));
        mvc.perform(get(PATH + "/" + created.get("id").asLong()).with(head)).andExpect(status().isOk())
                .andExpect(jsonPath("$.previous.revenue").value("0.00"));
        write(post(PATH), head, parameters).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_EXISTS"));
        parameters.put("periodEnd", "2026-02-28");
        write(post(PATH), head, parameters).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.periodEnd").exists());
    }

    @Test void refusalEndsPlanningAndRequiresAReason() throws Exception {
        var head = as(account(RoleCode.SALES_HEAD));
        var analyst = as(account(RoleCode.ANALYST));
        var region = region("BY-HM");
        var responsible = account(RoleCode.MANAGER);
        assign(responsible, region);
        var manager = as(responsible);
        var product = product();
        shipment(responsible, region, product, "2025-12-31", "3", "4.10");
        var parameters = parameters(region);
        parameters.put("managerId", responsible.getId());
        parameters.put("requestAnalysis", true);
        var recorded = read(write(post(PATH), head, parameters).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("AWAITING_ANALYSIS")));
        var path = PATH + "/" + recorded.get("id").asLong();
        mvc.perform(get(path).with(analyst)).andExpect(status().isOk())
                .andExpect(jsonPath("$.canAnalyze").value(true)).andExpect(jsonPath("$.salesSubmission.shipmentCount").value(1));
        mvc.perform(get(PATH).param("attention", "true").with(manager)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        var recommended = read(write(put(path + "/analysis"), analyst, Map.of("version", version(recorded), "weights",
                Map.of("salary", 40, "retail", 40, "population", 20), "recommendationText", "Оценить возможности производства"))
                .andExpect(status().isOk()));
        var excessiveDiscount = Map.of("productId", product.getId(), "plannedQuantity", "50", "plannedUnitPrice", "8.71");
        var blocked = read(write(put(path + "/items"), manager, Map.of("version", version(recommended),
                "items", List.of(excessiveDiscount), "submit", true)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NEEDS_CORRECTION"))
                .andExpect(jsonPath("$.validationNote", containsString(product.getSku())))
                .andExpect(jsonPath("$.validationNote", containsString("Минимальная цена 8.72 BYN"))));
        mvc.perform(get(PATH).param("attention", "true").with(head)).andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());

        var line = Map.of("productId", product.getId(), "plannedQuantity", "50", "plannedUnitPrice", "8.72");
        var submitted = read(write(put(path + "/items"), manager, Map.of("version", version(blocked), "items", List.of(line), "submit", true))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_REVIEW")));
        mvc.perform(get(path).with(head)).andExpect(status().isOk())
                .andExpect(jsonPath("$.planningCheck", containsString("Предельная скидка соблюдена")));
        product.setCurrentPrice(new BigDecimal("10.00"));
        products.saveAndFlush(product);
        write(post(path + "/review"), head, Map.of("version", version(submitted), "decision", "APPROVE",
                "reviewComment", "Учтён спрос покупателей")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DISCOUNT_LIMIT"))
                .andExpect(jsonPath("$.message", containsString("Минимальная цена 9.58 BYN")));
        mvc.perform(get(path).with(head)).andExpect(status().isOk())
                .andExpect(jsonPath("$.plan.status").value("IN_REVIEW"));
        write(post(path + "/review"), head, Map.of("version", version(submitted), "decision", "REJECT"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.reviewComment").exists());
        var rejected = read(write(post(path + "/review"), head, Map.of("version", version(submitted), "decision", "REJECT",
                "reviewComment", "Недостаточно производственных ресурсов")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED")));
        write(put(path + "/items"), manager, Map.of("version", version(rejected), "items", List.of(line)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_STAGE"));
        mvc.perform(get(path).with(head)).andExpect(status().isOk()).andExpect(jsonPath("$.canReview").value(false))
                .andExpect(jsonPath("$.reviewComment").value("Недостаточно производственных ресурсов"));
        mvc.perform(get(PATH + "/results").with(head)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    }

    @Test void headCanCancelAndDeleteAPlanWithItemsAndReuseItsPeriod() throws Exception {
        var head = as(account(RoleCode.SALES_HEAD));
        var region = region();
        var managerAccount = account(RoleCode.MANAGER);
        assign(managerAccount, region);
        var manager = as(managerAccount);
        var parameters = parameters(region);
        parameters.put("managerId", managerAccount.getId());
        parameters.put("requestAnalysis", true);
        var original = read(write(post(PATH), head, parameters).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("AWAITING_ANALYSIS")));
        var id = original.get("id").asLong();
        var path = PATH + "/" + id;
        var item = new PlanItem();
        item.setRegionalPlan(plans.findById(id).orElseThrow());
        item.setProduct(product());
        item.setPlannedQuantity(BigDecimal.ONE);
        item.setPlannedUnitPrice(new BigDecimal("4.50"));
        planItems.saveAndFlush(item);
        parameters.put("version", version(original));
        parameters.put("requestAnalysis", false);
        parameters.put("planningComment", "Уточнённое задание");
        var incomplete = read(write(put(path), head, parameters).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AWAITING_ANALYSIS")));

        mvc.perform(delete(path).param("version", Long.toString(version(incomplete))).with(manager).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post(path + "/cancel").param("version", Long.toString(version(original))).with(head).with(csrf()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_CHANGED"));
        var cancelled = read(mvc.perform(post(path + "/cancel").param("version", Long.toString(version(incomplete))).with(head).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED")));
        mvc.perform(get(path).with(head)).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].plannedAmount").value("4.50"));
        mvc.perform(get(PATH).param("attention", "true").with(manager)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        parameters.put("requestAnalysis", true);
        var replacement = read(write(post(PATH), head, parameters).andExpect(status().isCreated()));

        mvc.perform(delete(path).param("version", Long.toString(version(cancelled))).with(head).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get(path).with(head)).andExpect(status().isNotFound());
        assertThat(planItems.existsByRegionalPlanId(id)).isFalse();
        mvc.perform(get(PATH + "/" + replacement.get("id").asLong()).with(head)).andExpect(status().isOk());
    }

    @Test void importsTheLatestCompleteBelstatYearAndUsesItInPublishedAnalysis() throws Exception {
        regionalStatistics.deleteAllInBatch(); statisticsImports.deleteAllInBatch();
        var head = as(account(RoleCode.SALES_HEAD));
        var analyst = as(account(RoleCode.ANALYST));
        var responsible = account(RoleCode.MANAGER);
        var manager = as(responsible);
        var region = region("BY-VI");
        assign(responsible, region);
        for (String code : List.of("BY-BR", "BY-HO", "BY-HR", "BY-MI", "BY-MA", "BY-HM")) region(code);
        for (String code : List.of("ANNUAL_AVERAGE_SALARY", "ANNUAL_RETAIL_TURNOVER", "POPULATION")) {
            if (indicators.findByCode(code).isPresent()) continue;
            var indicator = new StatisticalIndicator();
            indicator.setCode(code);
            indicator.setName(code);
            indicator.setUnit("тест");
            indicator.setPeriodicity("YEAR");
            indicators.saveAndFlush(indicator);
        }
        int year = LocalDate.now(ZoneId.of("Europe/Minsk")).getYear() - 1;
        var salary = annualWorkbook("salary", year, false, "2 540,5");
        var turnover = annualWorkbook("turnover", year, true, "6000");
        var population = annualWorkbook("population", year, false, "1000");
        String endpoint = "/api/analytics/statistics";
        var importRequest = multipart(endpoint + "/import").file(salary).file(turnover).file(population)
                .param("turnoverUnit", "MILLION_BYN").param("populationUnit", "THOUSAND_PEOPLE");
        mvc.perform(multipart(endpoint + "/import").file(salary).file(turnover).file(population)
                .param("turnoverUnit", "MILLION_BYN").param("populationUnit", "THOUSAND_PEOPLE").with(manager).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(importRequest.with(analyst).with(csrf())).andExpect(status().isOk())
                .andExpect(jsonPath("$.year").value(year)).andExpect(jsonPath("$.regions").value(7));
        mvc.perform(multipart(endpoint + "/import").file(salary).file(turnover).file(population)
                .param("turnoverUnit", "MILLION_BYN").param("populationUnit", "THOUSAND_PEOPLE").with(analyst).with(csrf()))
                .andExpect(status().isOk());
        assertThat(regionalStatistics.count()).isEqualTo(21);
        assertThat(statisticsImports.count()).isEqualTo(2);
        mvc.perform(get(endpoint + "/latest").with(analyst)).andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("BELSTAT"))
                .andExpect(jsonPath("$.regions[0].averageSalary").value(2540.5))
                .andExpect(jsonPath("$.regions[0].retailPerCapita").value(6000))
                .andExpect(jsonPath("$.regions[0].population").value(1000000));

        shipment(responsible, region, product(), year + "-12-31", "2", "4.10");
        var parameters = parameters(region);
        parameters.put("periodStart", (year + 1) + "-01-01");
        parameters.put("periodEnd", (year + 1) + "-01-31");
        parameters.put("managerId", responsible.getId());
        parameters.put("requestAnalysis", true);
        var plan = read(write(post(PATH), head, parameters).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("AWAITING_ANALYSIS")));
        var path = PATH + "/" + plan.get("id").asLong();
        var weights = Map.of("salary", 40, "retail", 40, "population", 20);
        write(post(path + "/analysis/preview"), analyst, Map.of("version", version(plan), "weights", weights))
                .andExpect(status().isOk()).andExpect(jsonPath("$.calculation.source").value("BELSTAT"))
                .andExpect(jsonPath("$.calculation.periodStart").value(year + "-01-01"));
        write(put(path + "/analysis"), analyst, Map.of("version", version(plan), "weights", weights,
                "recommendationText", "Рекомендация по годовым данным")).andExpect(status().isOk());
        mvc.perform(get("/api/analytics/recommendations").with(head)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].source").value("BELSTAT"));
        mvc.perform(get("/api/analytics/recommendations/" + plan.get("id").asLong()).with(head)).andExpect(status().isOk())
                .andExpect(jsonPath("$.calculation.source").value("BELSTAT"));
        var pdfPath = "/api/analytics/recommendations/" + plan.get("id").asLong() + "/pdf";
        for (var actor : java.util.List.of(head, analyst)) {
            var response = mvc.perform(get(pdfPath).with(actor)).andExpect(status().isOk())
                    .andExpect(content().contentType("application/pdf"))
                    .andExpect(header().string("Cache-Control", "no-store")).andReturn().getResponse();
            try (var document = org.apache.pdfbox.Loader.loadPDF(response.getContentAsByteArray())) {
                assertThat(new org.apache.pdfbox.text.PDFTextStripper().getText(document))
                        .contains("Рекомендация по годовым данным", "Белстат", region.getName());
            }
        }
        mvc.perform(get(pdfPath).with(as(responsible))).andExpect(status().isForbidden());
        mvc.perform(get(pdfPath).with(as(account(RoleCode.ADMIN)))).andExpect(status().isForbidden());
        mvc.perform(get(pdfPath)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/analytics/recommendations/9223372036854775807/pdf").with(head)).andExpect(status().isNotFound());
    }

    @Test void rechecksChangedCostsAndStockBeforeApprovalAndStoresSuccessfulChecks() throws Exception {
        var head = as(account(RoleCode.SALES_HEAD));
        var analyst = as(account(RoleCode.ANALYST));
        var responsible = account(RoleCode.MANAGER);
        var manager = as(responsible);
        var admin = new AppPrincipal(account(RoleCode.ADMIN));
        var region = region("BY-VI"); assign(responsible, region);
        var product = product();
        var parameters = parameters(region);
        parameters.put("managerId", responsible.getId()); parameters.put("requestAnalysis", true);
        parameters.put("budgetLimit", "100.00");
        var plan = read(write(post(PATH), head, parameters).andExpect(status().isCreated()));
        var path = PATH + "/" + plan.get("id").asLong();
        var recommended = read(write(put(path + "/analysis"), analyst, Map.of("version", version(plan),
                "weights", Map.of("salary", 40, "retail", 40, "population", 20), "recommendationText", "План по текущим остаткам"))
                .andExpect(status().isOk()));
        var line = Map.of("productId", product.getId(), "plannedQuantity", "10", "plannedUnitPrice", "10.00");
        var ready = read(write(put(path + "/items"), manager, Map.of("version", version(recommended), "items", List.of(line), "submit", true))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_REVIEW")));
        internalData.importCosts(internalWorkbook(true, new Object[][]{{product.getSku(), "10.01", "01.01.2026"}}), admin);
        mvc.perform(get(path).with(head)).andExpect(status().isOk())
                .andExpect(jsonPath("$.planningCheck", containsString("превышен на 0.10 BYN")));
        var approval = Map.of("version", version(ready), "decision", "APPROVE", "reviewComment", "Обоснование меньшей выручки");
        write(post(path + "/review"), head, approval).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLANNING_LIMITS"))
                .andExpect(jsonPath("$.fieldErrors.budgetLimit", containsString("0.10")));
        assertThat(plans.findById(plan.get("id").asLong()).orElseThrow().getStatus()).isEqualTo(by.regsales.domain.PlanStatus.IN_REVIEW);
        assertThat(plans.findById(plan.get("id").asLong()).orElseThrow().getApprovedEconomicsSnapshot()).isNull();
        internalData.importCosts(internalWorkbook(true, new Object[][]{{product.getSku(), "10.00", "01.01.2026"}}), admin);
        internalData.importStocks(internalWorkbook(false, new Object[][]{{"01.01.2026", "Основной", product.getSku(), "10", "1"}}), admin);
        write(post(path + "/review"), head, approval).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLANNING_LIMITS"))
                .andExpect(jsonPath("$.message", containsString("не хватает 1")));
        internalData.importStocks(internalWorkbook(false, new Object[][]{{"01.01.2026", "Основной", product.getSku(), "12", "2"}}), admin);
        var evaluated = read(write(post(path + "/economics"), head, Map.of("version", version(ready))).andExpect(status().isOk()));
        var approved = read(write(post(path + "/review"), head, approval).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED")));
        assertThat(plans.findById(plan.get("id").asLong()).orElseThrow().getApprovedEconomicsSnapshot()).isNotBlank();
        mvc.perform(get(path).with(head)).andExpect(status().isOk())
                .andExpect(jsonPath("$.planningCheck", containsString("Лимит затрат соблюдён")))
                .andExpect(jsonPath("$.planningCheck", containsString("Товаров достаточно по срезу на 01.01.2026.")))
                .andExpect(jsonPath("$.planningCheck", containsString("100.00 BYN")));

        // Каталог, прайс и себестоимость меняются после утверждения.
        product.setCurrentPrice(new BigDecimal("42.00")); products.saveAndFlush(product);
        var history = new ProductPrice(); history.setProduct(product);
        history.setValidFrom(LocalDate.of(2026, 1, 1)); history.setValidTo(LocalDate.of(2026, 3, 31));
        history.setUnitPrice(new BigDecimal("30.00")); prices.saveAndFlush(history);
        internalData.importCosts(internalWorkbook(true, new Object[][]{{product.getSku(), "2.50", "01.01.2026"}}), admin);
        for (var viewer : List.of(head, manager)) {
            var frozen = read(write(post(path + "/economics"), viewer, Map.of("version", version(approved))).andExpect(status().isOk()));
            assertThat(frozen).isEqualTo(evaluated);
        }
        write(post(path + "/economics"), manager, Map.of("version", version(approved), "items", List.of(line)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_STAGE"));

        // Фактическое выполнение продолжает обновляться, плановая сумма прежняя.
        shipment(responsible, region, product, "2026-02-01", "2", "12.00");
        mvc.perform(get(path).with(head)).andExpect(status().isOk())
                .andExpect(jsonPath("$.plan.plannedRevenue").value("100.00"))
                .andExpect(jsonPath("$.actual.revenue").value("24.00"));
        var legacy = plans.findById(plan.get("id").asLong()).orElseThrow();
        legacy.setApprovedEconomicsSnapshot(null); legacy = plans.saveAndFlush(legacy);
        write(post(path + "/economics"), head, Map.of("version", legacy.getVersion()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_ECONOMICS_NOT_SAVED"));
    }

    @Test void managerCanInspectLatestStockByWarehouseWhileOtherRolesCannot() throws Exception {
        var head = as(account(RoleCode.SALES_HEAD));
        var analyst = as(account(RoleCode.ANALYST));
        var responsible = account(RoleCode.MANAGER);
        var manager = as(responsible);
        var outsider = as(account(RoleCode.MANAGER));
        var admin = new AppPrincipal(account(RoleCode.ADMIN));
        var region = region("BY-HM"); assign(responsible, region);
        var product = product();
        var parameters = parameters(region);
        parameters.put("managerId", responsible.getId()); parameters.put("requestAnalysis", true);
        var plan = read(write(post(PATH), head, parameters).andExpect(status().isCreated()));
        var path = PATH + "/" + plan.get("id").asLong();
        write(put(path + "/analysis"), analyst, Map.of("version", version(plan),
                "weights", Map.of("salary", 40, "retail", 40, "population", 20),
                "recommendationText", "Рекомендация для проверки остатков")).andExpect(status().isOk());
        stocks.deleteAllInBatch();
        mvc.perform(get(path + "/stocks").with(manager)).andExpect(status().isOk())
                .andExpect(jsonPath("$.stockDate").isEmpty()).andExpect(jsonPath("$.stocks").isEmpty());
        internalData.importStocks(internalWorkbook(false, new Object[][]{
                {"01.01.2026", "Основной", product.getSku(), "12", "2"},
                {"01.01.2026", "Магазин", product.getSku(), "5", "1"}}), admin);
        mvc.perform(get(path + "/stocks").with(manager)).andExpect(status().isOk())
                .andExpect(jsonPath("$.stockDate").value("2026-01-01"))
                .andExpect(jsonPath("$.stocks.length()").value(2))
                .andExpect(jsonPath("$.stocks[0].warehouse").value("Магазин"))
                .andExpect(jsonPath("$.stocks[0].availableQuantity").value("4.000"))
                .andExpect(jsonPath("$.stocks[1].availableQuantity").value("10.000"))
                .andExpect(jsonPath("$.stocks[0].unitCost").doesNotExist());
        mvc.perform(get(path + "/stocks").with(analyst)).andExpect(status().isForbidden());
        mvc.perform(get(path + "/stocks").with(head)).andExpect(status().isForbidden());
        mvc.perform(get(path + "/stocks").with(outsider)).andExpect(status().isNotFound());
    }

    @Test void absentInternalDataProducesConcreteRemarksAndBlocksApprovalUntilImported() throws Exception {
        var head = as(account(RoleCode.SALES_HEAD)); var analyst = as(account(RoleCode.ANALYST));
        var responsible = account(RoleCode.MANAGER); var manager = as(responsible);
        var region = region("BY-HM"); assign(responsible, region);
        var product = product(); costs.deleteAllInBatch(); stocks.deleteAllInBatch();
        var parameters = parameters(region); parameters.put("managerId", responsible.getId()); parameters.put("requestAnalysis", true);
        var plan = read(write(post(PATH), head, parameters).andExpect(status().isCreated()));
        var path = PATH + "/" + plan.get("id").asLong();
        var recommended = read(write(put(path + "/analysis"), analyst, Map.of("version", version(plan),
                "weights", Map.of("salary", 40, "retail", 40, "population", 20), "recommendationText", "Проект для проверки"))
                .andExpect(status().isOk()));
        var ready = read(write(put(path + "/items"), manager, Map.of("version", version(recommended), "items",
                List.of(Map.of("productId", product.getId(), "plannedQuantity", "10", "plannedUnitPrice", "60.00")), "submit", true))
                .andExpect(status().isOk()));
        mvc.perform(get(path).with(head)).andExpect(status().isOk())
                .andExpect(jsonPath("$.planningCheck", containsString("нет себестоимости")))
                .andExpect(jsonPath("$.planningCheck", containsString("Складские остатки не загружены")));
        write(post(path + "/review"), head, Map.of("version", version(ready), "decision", "APPROVE"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLANNING_LIMITS"));
    }

    private static MockMultipartFile internalWorkbook(boolean costs, Object[][] rows) throws Exception {
        var headers = costs ? List.of("Артикул", "Себестоимость единицы, BYN", "Дата начала действия")
                : List.of("Дата среза", "Склад", "Артикул", "Остаток", "Резерв под существующие обязательства");
        try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var sheet = workbook.createSheet(costs ? "Себестоимость" : "Остатки");
            var header = sheet.createRow(0);
            for (int c = 0; c < headers.size(); c++) header.createCell(c).setCellValue(headers.get(c));
            for (int r = 0; r < rows.length; r++) {
                var row = sheet.createRow(r + 1);
                for (int c = 0; c < rows[r].length; c++) row.createCell(c).setCellValue(rows[r][c].toString());
            }
            workbook.write(output);
            return new MockMultipartFile("file", "internal.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", output.toByteArray());
        }
    }

    private static MockMultipartFile annualWorkbook(String field, int year, boolean transposed, String value) throws Exception {
        var names = List.of("Брестская область", "Витебская", "Гомельская", "Гродненская область",
                "Минская область", "Могилёвская", "г.Минск");
        try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var sheet = workbook.createSheet("Годовые показатели");
            sheet.createRow(0).createCell(0).setCellValue("Тестовая таблица");
            var header = sheet.createRow(1);
            if (transposed) {
                var values = sheet.createRow(2);
                values.createCell(0).setCellValue(year);
                for (int index = 0; index < names.size(); index++) {
                    header.createCell(index + 1).setCellValue(names.get(index));
                    values.createCell(index + 1).setCellValue(value);
                }
            } else {
                header.createCell(1).setCellValue((year - 1) + " г.");
                header.createCell(2).setCellValue(year);
                header.createCell(3).setCellValue(year + 1);
                for (int index = 0; index < names.size(); index++) {
                    var row = sheet.createRow(index + 2);
                    row.createCell(0).setCellValue(names.get(index));
                    row.createCell(1).setCellValue("999");
                    row.createCell(2).setCellValue(value);
                    if (index == 0) row.createCell(3).setCellValue("123");
                }
            }
            workbook.write(output);
            return new MockMultipartFile(field, field + ".xlsx",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", output.toByteArray());
        }
    }

    @Test void archivedTrainingRecommendationCanBeReadButCannotBeSubmittedAsOfficialAnalysis() throws Exception {
        var head = as(account(RoleCode.SALES_HEAD)); var analyst = as(account(RoleCode.ANALYST));
        var responsible = account(RoleCode.MANAGER); var manager = as(responsible); var region = region("BY-VI"); assign(responsible, region);
        var parameters = parameters(region); parameters.put("managerId", responsible.getId()); parameters.put("requestAnalysis", true);
        var plan = read(write(post(PATH), head, parameters).andExpect(status().isCreated()));
        var path = PATH + "/" + plan.get("id").asLong();
        var updated = read(write(put(path + "/analysis"), analyst, Map.of("version",version(plan),"weights",Map.of("salary",40,"retail",40,"population",20),"recommendationText","Архивная рекомендация")).andExpect(status().isOk()));
        var calculation = calculations.findAll().getFirst();
        calculation.setInputSnapshot(calculation.getInputSnapshot().replace("BELSTAT","TRAINING")); calculations.saveAndFlush(calculation);
        var product = product();
        mvc.perform(get(path).with(manager)).andExpect(status().isOk()).andExpect(jsonPath("$.recommendation.publication.source").value("TRAINING"));
        write(put(path + "/items"), manager, Map.of("version",version(updated),"submit",true,"items",List.of(Map.of("productId",product.getId(),"plannedQuantity","100","plannedUnitPrice","9.10"))))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PLAN_TRAINING_ANALYSIS"));
        assertThat(planItems.count()).isZero();
        assertThat(plans.findById(plan.get("id").asLong()).orElseThrow().getStatus()).isEqualTo(by.regsales.domain.PlanStatus.IN_PROGRESS);
    }

    @Test void missingOfficialDataBlocksNewCalculationAndDoesNotInventPopulation() throws Exception {
        regionalStatistics.deleteAllInBatch(); statisticsImports.deleteAllInBatch();
        var head = as(account(RoleCode.SALES_HEAD)); var analyst = as(account(RoleCode.ANALYST));
        var responsible = account(RoleCode.MANAGER); var region = region("BY-VI"); assign(responsible, region);
        var parameters = parameters(region); parameters.put("managerId", responsible.getId()); parameters.put("requestAnalysis", true);
        var plan = read(write(post(PATH), head, parameters).andExpect(status().isCreated()));
        var path = PATH + "/" + plan.get("id").asLong();
        var body = Map.of("version",version(plan),"weights",Map.of("salary",40,"retail",40,"population",20));
        write(post(path + "/analysis/preview"), analyst, body).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("OFFICIAL_STATISTICS_REQUIRED"));
        write(post(path + "/analysis/sensitivity"), analyst, body).andExpect(status().isUnprocessableEntity());
        assertThat(calculations.count()).isZero(); assertThat(recommendations.count()).isZero();
        assertThat(plans.findById(plan.get("id").asLong()).orElseThrow().getStatus()).isEqualTo(by.regsales.domain.PlanStatus.AWAITING_ANALYSIS);
    }

    private static Map<String, Object> parameters(Region region) {
        return new HashMap<>(Map.of("regionId", region.getId(), "periodStart", "2026-01-01", "periodEnd", "2026-03-31",
                "targetRevenue", "600", "budgetLimit", "500.25", "maxDiscountPercent", "4.25", "planningComment", "План на квартал"));
    }

    private ResultActions write(MockHttpServletRequestBuilder request, RequestPostProcessor actor, Map<String, ?> body) throws Exception {
        return mvc.perform(request.with(actor).with(csrf()).contentType("application/json").content(json.writeValueAsBytes(body)));
    }



    private JsonNode read(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsByteArray());
    }

    private static long version(JsonNode plan) {
        return plan.get("version").asLong();
    }

    private AppUser account(RoleCode code) {
        var role = roles.findByCode(code).orElseGet(() -> {
            var entry = new Role();
            entry.setCode(code);
            entry.setName(code.name());
            return roles.saveAndFlush(entry);
        });
        var user = new AppUser();
        user.setLogin("plan-" + UUID.randomUUID());
        user.setEmail(user.getLogin() + "@example.test");
        user.setFullName("Сотрудник сбыта");
        user.setRole(role);
        return users.saveAndFlush(user);
    }

    private static RequestPostProcessor as(AppUser user) {
        var principal = new AppPrincipal(user);
        return authentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
    }

    private Region region() {
        return region("P-" + UUID.randomUUID().toString().substring(0, 8));
    }

    private Region region(String code) {
        return regions.findAllByActiveTrueOrderByNameAsc().stream().filter(region -> region.getCode().equals(code)).findFirst().orElseGet(() -> {
            var region = new Region();
            region.setCode(code);
            region.setName("Область " + region.getCode());
            return regions.saveAndFlush(region);
        });
    }

    private RegionAssignment assign(AppUser user, Region region) {
        var assignment = new RegionAssignment();
        assignment.setRegion(region);
        assignment.setManager(user);
        assignment.setStartDate(LocalDate.now(ZoneId.of("Europe/Minsk")).minusDays(2));
        return assignments.saveAndFlush(assignment);
    }

    private Product product() {
        var product = new Product();
        product.setSku("PLAN-" + UUID.randomUUID());
        product.setName("Розетка");
        product.setCurrentPrice(new BigDecimal("9.10"));
        products.saveAndFlush(product);
        var cost = new by.regsales.domain.ProductCost();
        cost.setProduct(product); cost.setUnitCost(new BigDecimal("1.00")); cost.setValidFrom(LocalDate.of(2020, 1, 1));
        costs.saveAndFlush(cost);
        var stock = new by.regsales.domain.StockBalance();
        stock.setProduct(product); stock.setSnapshotDate(LocalDate.of(2026, 1, 1)); stock.setWarehouse("Тестовый склад");
        stock.setQuantity(new BigDecimal("10000")); stock.setReservedQuantity(BigDecimal.ZERO);
        stocks.saveAndFlush(stock);
        return product;
    }

    private void shipment(AppUser user, Region region, Product product, String date, String quantity, String price) {
        var row = new Shipment();
        row.setRegion(region);
        row.setRecordedByUser(user);
        row.setProduct(product);
        row.setShipmentDate(LocalDate.parse(date));
        row.setQuantity(new BigDecimal(quantity));
        row.setUnitPrice(new BigDecimal(price));
        shipments.saveAndFlush(row);
    }
}
