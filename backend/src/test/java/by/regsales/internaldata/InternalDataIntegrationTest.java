package by.regsales.internaldata;

import by.regsales.domain.*;
import by.regsales.planning.PlanDtos.LineInput;
import by.regsales.repository.*;
import by.regsales.security.AppPrincipal;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Transactional
class InternalDataIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired InternalDataService service;
    @Autowired ProductRepository products;
    @Autowired ProductCostRepository costs;
    @Autowired StockBalanceRepository stocks;
    @Autowired InternalDataImportRepository imports;
    @Autowired AppUserRepository users;
    @Autowired RoleRepository roles;
    private static final String BASE = "/api/internal-data";
    private static final String[] COST_HEADERS = {"Артикул", "Себестоимость единицы, BYN", "Дата начала действия"};
    private static final String[] STOCK_HEADERS = {"Дата среза", "Склад", "Артикул", "Остаток", "Резерв под существующие обязательства"};

    @Test void onlyAdminCanReadImportAndDownloadTemplatesAndThereAreNoManualWriteEndpoints() throws Exception {
        var product = product();
        for (var role : List.of(RoleCode.MANAGER, RoleCode.ANALYST, RoleCode.SALES_HEAD)) {
            var user = as(account(role));
            mvc.perform(get(BASE).with(user)).andExpect(status().isForbidden());
            mvc.perform(get(BASE + "/costs/template").with(user)).andExpect(status().isForbidden());
            mvc.perform(multipart(BASE + "/costs/import").file(costFile(new Object[][]{{product.getSku(), "2.50", "01.01.2026"}})).with(user).with(csrf()))
                    .andExpect(status().isForbidden());
        }
        var admin = as(account(RoleCode.ADMIN));
        mvc.perform(get(BASE).with(admin)).andExpect(status().isOk());
        mvc.perform(get(BASE + "/costs/template").with(admin)).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("product_costs.xlsx")));
        mvc.perform(post(BASE).with(admin).with(csrf()).contentType("application/json").content("{}"))
                .andExpect(status().isMethodNotAllowed());
        mvc.perform(multipart(BASE + "/costs/import").file(costFile(new Object[][]{{product.getSku(), "2.50", "01.01.2026"}})).with(admin))
                .andExpect(status().isForbidden());
    }

    @Test void importsDatedCostsAndStocksWithAuditAndUpdatesCostsWithoutDuplicates() throws Exception {
        var product = product();
        var admin = account(RoleCode.ADMIN);
        var actor = as(admin);
        var file = costFile(new Object[][]{{product.getSku(), "2,50", "01.01.2026"}, {product.getSku(), "3.10", "2026-07-01"}});
        mvc.perform(multipart(BASE + "/costs/import").file(file).with(actor).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rows").value(2));
        service.importCosts(costFile(new Object[][]{{product.getSku(), "2.75", "01.01.2026"}}), new AppPrincipal(admin));
        assertThat(costs.findByProductIdInAndValidFromLessThanEqual(List.of(product.getId()), LocalDate.of(2026, 12, 31))).hasSize(2);
        assertThat(costs.findByProductIdAndValidFrom(product.getId(), LocalDate.of(2026, 1, 1)).orElseThrow().getUnitCost()).isEqualByComparingTo("2.75");
        mvc.perform(multipart(BASE + "/stocks/import").file(stockFile(new Object[][]{{"01.01.2026", "Основной", product.getSku(), 100, 35}})).with(actor).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.stockDate").value("2026-01-01"));
        mvc.perform(get(BASE).with(actor)).andExpect(status().isOk())
                .andExpect(jsonPath("$.stocks[0].availableQuantity").isString())
                .andExpect(jsonPath("$.history[0].filename").value("stock_balances.xlsx"))
                .andExpect(jsonPath("$.history[0].importedBy").value("Администратор импорта"))
                .andExpect(jsonPath("$.history.length()").value(3));
        assertThat(service.overview(new AppPrincipal(admin)).stocks().getFirst().availableQuantity()).isEqualByComparingTo("65");
    }

    @Test void badRowsAndUnknownSkusDoNotPartiallySaveOrReplaceExistingSnapshot() throws Exception {
        var p = product(); var admin = new AppPrincipal(account(RoleCode.ADMIN));
        service.importCosts(costFile(new Object[][]{{p.getSku(), "2.50", "01.01.2026"}}), admin);
        service.importStocks(stockFile(new Object[][]{{"01.01.2026", "Основной", p.getSku(), 50, 10}}), admin);
        var costCount = costs.count(); var stockCount = stocks.count(); var auditCount = imports.count();
        mvc.perform(multipart(BASE + "/costs/import").file(costFile(new Object[][]{{p.getSku(), "9.50", "01.01.2026"}, {"UNKNOWN", "3", "01.01.2026"}})).with(as(admin)).with(csrf()))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("UNKNOWN_SKU"));
        mvc.perform(multipart(BASE + "/stocks/import").file(stockFile(new Object[][]{{"01.01.2026", "Основной", p.getSku(), 50, 51}})).with(as(admin)).with(csrf()))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.fieldErrors['Строка 2 · Резерв под существующие обязательства']", containsString("превышать")));
        mvc.perform(multipart(BASE + "/stocks/import").file(stockFile(new Object[][]{{"01.01.2026", "Основной", p.getSku(), 50, 10}, {"02.01.2026", "Другой", p.getSku(), 20, 0}})).with(as(admin)).with(csrf()))
                .andExpect(status().isUnprocessableEntity());
        assertThat(costs.count()).isEqualTo(costCount); assertThat(stocks.count()).isEqualTo(stockCount); assertThat(imports.count()).isEqualTo(auditCount);
        assertThat(costs.findByProductIdAndValidFrom(p.getId(), LocalDate.of(2026, 1, 1)).orElseThrow().getUnitCost()).isEqualByComparingTo("2.50");
        assertThat(service.overview(admin).stocks().getFirst().availableQuantity()).isEqualByComparingTo("40");
    }

    @Test void rejectsNegativeBlankDuplicatePrecisionAndFormulaValues() throws Exception {
        var p = product(); var actor = as(account(RoleCode.ADMIN));
        for (var value : Arrays.asList("-1", "0", "", "1.001")) {
            mvc.perform(multipart(BASE + "/costs/import").file(costFile(new Object[][]{{p.getSku(), value, "01.01.2026"}})).with(actor).with(csrf()))
                    .andExpect(status().isUnprocessableEntity());
        }
        for (var value : Arrays.asList("-1", "", "1.0001")) {
            mvc.perform(multipart(BASE + "/stocks/import").file(stockFile(new Object[][]{{"01.01.2026", "Основной", p.getSku(), value, 0}})).with(actor).with(csrf()))
                    .andExpect(status().isUnprocessableEntity());
        }
        var row = new Object[]{p.getSku(), "2.50", "01.01.2026"};
        mvc.perform(multipart(BASE + "/costs/import").file(costFile(new Object[][]{row, row})).with(actor).with(csrf()))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(multipart(BASE + "/costs/import").file(file("Себестоимость", COST_HEADERS, new Object[][]{{p.getSku(), "=1+2", "01.01.2026"}})).with(actor).with(csrf()))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(multipart(BASE + "/stocks/import").file(stockFile(new Object[][]{{"01.01.9999", "Основной", p.getSku(), 10, 0}})).with(actor).with(csrf()))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test void newSnapshotReplacesTheWholeDateAndDoesNotMixDatesOrRetainMissingProducts() throws Exception {
        var p = product(); var other = product(); var admin = new AppPrincipal(account(RoleCode.ADMIN));
        service.importStocks(stockFile(new Object[][]{{"01.01.2026", "Основной", p.getSku(), 50, 10}, {"01.01.2026", "Основной", other.getSku(), 80, 0}}), admin);
        service.importStocks(stockFile(new Object[][]{{"02.01.2026", "Основной", p.getSku(), 12, 2}}), admin);
        var view = service.overview(admin);
        assertThat(view.stockDate()).isEqualTo(LocalDate.of(2026, 1, 2)); assertThat(view.stocks()).hasSize(1);
        assertThat(view.stocks().getFirst().availableQuantity()).isEqualByComparingTo("10");
        service.importStocks(stockFile(new Object[][]{{"02.01.2026", "Другой", other.getSku(), 15, 0}}), admin);
        var rows = stocks.findBySnapshotDateOrderByWarehouseAscProductSkuAsc(LocalDate.of(2026, 1, 2));
        assertThat(rows).hasSize(1); assertThat(rows.getFirst().getProduct().getId()).isEqualTo(other.getId());
        var check = service.check(plan("100"), List.of(line(p, "1")));
        assertThat(check.issues()).containsKey("stock." + p.getId());
    }

    @Test void computesBudgetAtPlanDateAndAggregatesFreeStockAcrossWarehouses() throws Exception {
        var p = product(); var admin = new AppPrincipal(account(RoleCode.ADMIN));
        service.importCosts(costFile(new Object[][]{{p.getSku(), "3.33", "01.01.2026"}, {p.getSku(), "99.00", "01.07.2026"}}), admin);
        service.importStocks(stockFile(new Object[][]{{"01.01.2026", "A", p.getSku(), 8, 3}, {"01.01.2026", "Б", p.getSku(), 10, 5}}), admin);
        var exact = service.check(plan("33.30"), List.of(line(p, "10")));
        assertThat(exact.totalCost()).isEqualByComparingTo("33.30"); assertThat(exact.issues()).isEmpty();
        var exceeded = service.check(plan("33.29"), List.of(line(p, "10")));
        assertThat(exceeded.issues()).containsKey("budgetLimit"); assertThat(exceeded.issues().get("budgetLimit")).contains("0.01");
        var shortStock = service.check(plan("100"), List.of(line(p, "10.001")));
        assertThat(shortStock.issues()).containsKey("stock." + p.getId());
        assertThat(shortStock.issues().get("stock." + p.getId())).contains("не хватает 0.001");
        var fractional = service.check(plan("0.01"), List.of(line(p, "0.003")));
        assertThat(fractional.totalCost()).isEqualByComparingTo("0.01");
    }

    @Test void missingCostOrSnapshotIsAnUnperformedCheckNotAZeroOrSuccessfulCheck() throws Exception {
        var p = product();
        var missing = service.check(plan("100"), List.of(line(p, "1")));
        assertThat(missing.totalCost()).isNull();
        assertThat(missing.issues()).containsKeys("cost." + p.getId(), "stocks");
        var admin = new AppPrincipal(account(RoleCode.ADMIN));
        service.importCosts(costFile(new Object[][]{{p.getSku(), "3.00", "01.07.2026"}}), admin);
        service.importStocks(stockFile(new Object[][]{{"01.01.2026", "A", p.getSku(), 10, 10}}), admin);
        var futureCost = service.check(plan("100"), List.of(line(p, "1")));
        assertThat(futureCost.totalCost()).isNull();
        assertThat(futureCost.issues()).containsKeys("cost." + p.getId(), "stock." + p.getId());
    }

    private RegionalPlan plan(String budget) {
        var p = new RegionalPlan(); p.setPeriodStart(LocalDate.of(2026, 1, 1)); p.setBudgetLimit(new BigDecimal(budget)); return p;
    }
    private LineInput line(Product p, String quantity) { return new LineInput(p.getId(), new BigDecimal(quantity), new BigDecimal("10")); }
    private Product product() {
        var p = new Product(); p.setSku("INPUT-" + UUID.randomUUID()); p.setName("Розетка"); p.setCurrentPrice(new BigDecimal("10")); return products.saveAndFlush(p);
    }
    private AppUser account(RoleCode code) {
        var role = roles.findByCode(code).orElseGet(() -> { var r = new Role(); r.setCode(code); r.setName(code.name()); return roles.saveAndFlush(r); });
        var u = new AppUser(); u.setLogin("input-" + UUID.randomUUID()); u.setEmail(u.getLogin() + "@example.test"); u.setFullName("Администратор импорта"); u.setRole(role); return users.saveAndFlush(u);
    }
    private RequestPostProcessor as(AppUser user) { return as(new AppPrincipal(user)); }
    private RequestPostProcessor as(AppPrincipal principal) { return authentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities())); }
    private MockMultipartFile costFile(Object[][] rows) throws Exception { return file("Себестоимость", COST_HEADERS, rows); }
    private MockMultipartFile stockFile(Object[][] rows) throws Exception { return file("Остатки", STOCK_HEADERS, rows); }
    private MockMultipartFile file(String sheetName, String[] headers, Object[][] rows) throws Exception {
        try (var w = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
            var s = w.createSheet(sheetName); var h = s.createRow(0);
            for (int i=0; i<headers.length; i++) h.createCell(i).setCellValue(headers[i]);
            for (int r=0; r<rows.length; r++) {
                var row = s.createRow(r+1);
                for (int c=0; c<rows[r].length; c++) {
                    var value = rows[r][c]; var cell = row.createCell(c);
                    if (value instanceof Number n) cell.setCellValue(n.doubleValue());
                    else if (value != null && value.toString().startsWith("=")) cell.setCellFormula(value.toString().substring(1));
                    else if (value != null) cell.setCellValue(value.toString());
                }
            }
            w.write(out);
            return new MockMultipartFile("file", sheetName.equals("Остатки") ? "stock_balances.xlsx" : "product_costs.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", out.toByteArray());
        }
    }
}
