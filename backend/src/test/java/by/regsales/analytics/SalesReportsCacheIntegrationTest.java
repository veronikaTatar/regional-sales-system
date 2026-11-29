package by.regsales.analytics;

import by.regsales.domain.*;
import by.regsales.planning.PlanService;
import by.regsales.repository.*;
import by.regsales.security.AppPrincipal;
import by.regsales.shipment.ShipmentDtos;
import by.regsales.shipment.ShipmentService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {"app.analytics-cache.enabled=true", "spring.data.redis.port=${REDIS_TEST_PORT:16379}",
        "spring.datasource.url=jdbc:h2:mem:salescache;MODE=MySQL;DB_CLOSE_DELAY=-1"})
@org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "REDIS_TEST_PORT", matches = "\\d+")
class SalesReportsCacheIntegrationTest {
    @Autowired org.springframework.test.web.servlet.MockMvc mvc;
    @Autowired by.regsales.auth.TokenService tokens;
    @Autowired ShipmentService shipmentService;
    @Autowired PlanService planService;
    @Autowired AnalyticsCache cache;
    @Autowired StringRedisTemplate redis;
    @Autowired AppUserRepository users;
    @Autowired RoleRepository roles;
    @Autowired RegionRepository regions;
    @Autowired ProductRepository products;
    @Autowired RegionAssignmentRepository assignments;
    @Autowired RegionalPlanRepository plans;
    @Autowired PlatformTransactionManager transactions;
    @MockitoSpyBean ShipmentRepository shipments;
    @MockitoSpyBean PlanItemRepository items;
    private Region region;
    private Product product;
    private AppUser manager, analyst, head;
    private RegionalPlan plan;
    private final LocalDate from = LocalDate.of(2025, 1, 1), to = LocalDate.of(2025, 1, 31);

    @BeforeEach void setup() {
        cache.invalidateAfterCommit();
        manager = account(RoleCode.MANAGER); analyst = account(RoleCode.ANALYST); head = account(RoleCode.SALES_HEAD);
        region = new Region(); region.setCode(UUID.randomUUID().toString().substring(0, 8)); region.setName(region.getCode());
        region = regions.saveAndFlush(region);
        product = new Product(); product.setSku(UUID.randomUUID().toString()); product.setName("Товар"); product.setCurrentPrice(new BigDecimal("10"));
        product = products.saveAndFlush(product);
        var assignment = new RegionAssignment(); assignment.setManager(manager); assignment.setRegion(region);
        assignment.setStartDate(LocalDate.of(2020, 1, 1)); assignments.saveAndFlush(assignment);
        plan = new RegionalPlan(); plan.setRegion(region); plan.setPeriodStart(from); plan.setPeriodEnd(to);
        plan.setCreatedByUser(head); plan.setAssignedManager(manager); plan.setStatus(PlanStatus.APPROVED);
        plan = plans.saveAndFlush(plan);
        var item = new PlanItem(); item.setRegionalPlan(plan); item.setProduct(product);
        item.setPlannedQuantity(new BigDecimal("5")); item.setPlannedUnitPrice(new BigDecimal("10")); items.saveAndFlush(item);
        addShipment("2", "10");
        clearInvocations(shipments, items);
    }

    @AfterEach void cleanup() {
        shipments.deleteAllInBatch(); items.deleteAllInBatch(); plans.deleteAllInBatch();
        cache.invalidateAfterCommit();
    }

    @Test void cachesShipmentSummaryByFiltersAndInvalidatesOnCreateAndImport() {
        var filters = filters();
        assertThat(shipmentService.summary(filters, principal(analyst)).current().rows().getFirst().revenue()).isEqualByComparingTo("20");
        shipmentService.summary(filters, principal(analyst));
        verify(shipments, times(1)).summarize(region.getId(), product.getId(), from, to);
        shipmentService.summary(new ShipmentDtos.SummaryFilters(region.getId(), null, from, to), principal(analyst));
        verify(shipments, times(1)).summarize(region.getId(), null, from, to);
        addShipment("3", "10");
        assertThat(shipmentService.summary(filters, principal(analyst)).current().rows().getFirst().revenue()).isEqualByComparingTo("50");
        shipmentService.importRows(List.of(new ShipmentDtos.ImportRow(1, UUID.randomUUID().toString(), region.getCode(),
                product.getSku(), from, new BigDecimal("1"), new BigDecimal("7"))), principal(manager));
        assertThat(shipmentService.summary(filters, principal(analyst)).current().rows().getFirst().revenue()).isEqualByComparingTo("57");
        verify(shipments, times(3)).summarize(region.getId(), product.getId(), from, to);
    }

    @Test void cachesPlannedAndActualRevenueAndProductFactsButRechecksAccess() {
        var first = planService.results(principal(head));
        assertThat(first.getFirst().plan().plannedRevenue()).isEqualByComparingTo("50");
        assertThat(first.getFirst().actualRevenue()).isEqualByComparingTo("20");
        assertThat(planService.results(principal(head))).isEqualTo(first);
        verify(shipments, times(1)).factByPlan(List.of(plan.getId()));
        verify(items, times(1)).revenueByPlan(List.of(plan.getId()));
        assertThat(planService.detail(plan.getId(), principal(head)).actual().revenue()).isEqualByComparingTo("20");
        assertThat(planService.detail(plan.getId(), principal(head)).items().getFirst().actual().quantity()).isEqualByComparingTo("2");
        verify(shipments, times(1)).factByProduct(region.getId(), from, to);
        // A manager without access cannot reuse the cached head's result set.
        assertThat(planService.results(principal(manager))).isEmpty();
        addShipment("4", "10");
        assertThat(planService.results(principal(head)).getFirst().actualRevenue()).isEqualByComparingTo("60");
        assertThat(planService.detail(plan.getId(), principal(head)).actual().revenue()).isEqualByComparingTo("60");
        verify(shipments, times(2)).factByPlan(List.of(plan.getId()));
        shipmentService.summary(filters(), principal(analyst));
        analyst.setActive(false); users.saveAndFlush(analyst);
        assertThatThrownBy(() -> shipmentService.summary(filters(), principal(analyst)))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    }

    @Test void rolledBackShipmentDoesNotInvalidateOrChangeReport() {
        var first = shipmentService.summary(filters(), principal(analyst));
        var generation = generation();
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            addShipment("8", "10");
            transaction.setRollbackOnly();
        });
        assertThat(generation()).isEqualTo(generation);
        assertThat(shipmentService.summary(filters(), principal(analyst))).isEqualTo(first);
        verify(shipments, times(1)).summarize(region.getId(), product.getId(), from, to);
    }

    @Test void planWritesInvalidateAndRolledBackPlanWritesDoNot() {
        planService.results(principal(head));
        var draft = new RegionalPlan(); draft.setRegion(region); draft.setPeriodStart(from.plusMonths(1));
        draft.setPeriodEnd(to.plusMonths(1).withDayOfMonth(28)); draft.setCreatedByUser(head);
        draft = plans.saveAndFlush(draft);
        var id = draft.getId(); var version = draft.getVersion(); var generation = generation();
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            planService.cancel(id, version, principal(head)); transaction.setRollbackOnly();
        });
        assertThat(generation()).isEqualTo(generation);
        planService.cancel(id, version, principal(head));
        assertThat(generation()).isNotEqualTo(generation);
        planService.results(principal(head));
        verify(shipments, times(2)).factByPlan(List.of(plan.getId()));
    }

    @Test void cachedReportsStillRequireValidJwtAndCurrentRole() throws Exception {
        var headTokens = tokens.start(head.getId());
        var analystTokens = tokens.start(analyst.getId());
        var managerTokens = tokens.start(manager.getId());
        var request = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/plans/results");
        mvc.perform(request.header("Authorization", "Bearer " + headTokens.accessToken()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        // Repeat after filling the cache, then revoke the real JWT grant.
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/plans/results")
                .header("Authorization", "Bearer " + headTokens.accessToken()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        tokens.revoke(headTokens.refreshToken());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/plans/results")
                .header("Authorization", "Bearer " + headTokens.accessToken()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/plans/results"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/shipments/summary")
                .header("Authorization", "Bearer " + analystTokens.accessToken()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/shipments/summary")
                .header("Authorization", "Bearer " + managerTokens.accessToken()))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
    }

    private String generation() { return redis.opsForValue().get("regsales:sales-reports:v1:generation"); }
    private ShipmentDtos.SummaryFilters filters() { return new ShipmentDtos.SummaryFilters(region.getId(), product.getId(), from, to); }
    private void addShipment(String quantity, String price) {
        shipmentService.create(new ShipmentDtos.Input(region.getId(), product.getId(), from,
                new BigDecimal(quantity), new BigDecimal(price), UUID.randomUUID().toString()), principal(manager));
    }
    private AppPrincipal principal(AppUser account) { return new AppPrincipal(account); }
    private AppUser account(RoleCode code) {
        var role = roles.findByCode(code).orElseGet(() -> {
            var entry = new Role(); entry.setCode(code); entry.setName(code.name()); return roles.saveAndFlush(entry);
        });
        var user = new AppUser(); user.setRole(role); user.setLogin(UUID.randomUUID().toString());
        user.setEmail(user.getLogin() + "@example.test"); user.setFullName("Сотрудник"); return users.saveAndFlush(user);
    }
}
