package by.regsales.planning;

import by.regsales.analytics.AnalyticsDtos.Estimate;
import by.regsales.analytics.AnalyticsDtos.PreviewInput;
import by.regsales.analytics.AnalyticsDtos.PublishInput;
import by.regsales.analytics.AnalyticsDtos.Recommendation;
import by.regsales.analytics.AnalyticsService;
import by.regsales.analytics.AnalyticsCache;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import by.regsales.analytics.PurchasingPowerCalculator;
import by.regsales.catalog.RegionScopeService;
import by.regsales.common.ApiException;
import by.regsales.internaldata.InternalDataService;
import by.regsales.common.CalendarPeriod;
import by.regsales.domain.AppUser;
import by.regsales.domain.PlanItem;
import by.regsales.domain.PlanStatus;
import by.regsales.domain.Product;
import by.regsales.domain.ProductPrice;
import by.regsales.domain.Region;
import by.regsales.domain.RegionalPlan;
import by.regsales.domain.RoleCode;
import by.regsales.repository.AppUserRepository;
import by.regsales.repository.PlanItemRepository;
import by.regsales.repository.ProductPriceRepository;
import by.regsales.repository.ProductRepository;
import by.regsales.repository.RegionAssignmentRepository;
import by.regsales.repository.RegionRepository;
import by.regsales.repository.RegionalPlanRepository;
import by.regsales.repository.RoleRepository;
import by.regsales.repository.ShipmentRepository;
import by.regsales.security.AppPrincipal;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static by.regsales.planning.PlanDtos.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PlanService {
    private static final ZoneId MINSK = ZoneId.of("Europe/Minsk");
    private static final BigDecimal ZERO_REVENUE = BigDecimal.ZERO.setScale(2);
    private static final Sales NO_SALES = new Sales(BigDecimal.ZERO, ZERO_REVENUE);
    private static final Set<PlanStatus> SALES_WAITING_STATUSES = Set.of(PlanStatus.AWAITING_SALES_DATA, PlanStatus.SALES_REVISION);
    private final RegionalPlanRepository plans;
    private final RoleRepository roles;
    private final PlanItemRepository items;
    private final AppUserRepository users;
    private final RegionRepository regions;
    private final RegionAssignmentRepository assignments;
    private final RegionScopeService regionScope;
    private final ProductRepository products;
    private final ProductPriceRepository prices;
    private final ShipmentRepository shipments;
    private final AnalyticsService analytics;
    private final Validator validator;
    private final InternalDataService internalData;
    private final AnalyticsCache cache;
    private final ObjectMapper json;

    public List<RegionChoice> options(AppPrincipal actor) {
        requireRole(actor, RoleCode.SALES_HEAD);
        var byRegion = assignments.findActiveAssignments(LocalDate.now(MINSK), RoleCode.MANAGER).stream()
                .collect(Collectors.groupingBy(assignment -> assignment.getRegion().getId(),
                        Collectors.mapping(assignment -> ManagerChoice.from(assignment.getManager()), Collectors.toList())));
        return regions.findAllByActiveTrueOrderByNameAsc().stream()
                .map(region -> new RegionChoice(region.getId(), region.getName(), byRegion.getOrDefault(region.getId(), List.of())))
                .toList();
    }

    public List<Summary> list(AppPrincipal actor, boolean attention) {
        return summarize(visiblePlans(account(actor), attention));
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public List<Result> results(AppPrincipal actor) {
        var user = account(actor);
        var approved = user.getRole().getCode() == RoleCode.MANAGER
                ? visiblePlans(user, false).stream().filter(plan -> plan.getStatus() == PlanStatus.APPROVED).toList()
                : plans.findByStatusOrderByPeriodStartDescIdDesc(PlanStatus.APPROVED);
        if (approved.isEmpty()) return List.of();
        var ids = approved.stream().map(RegionalPlan::getId).sorted().toList();
        var totals = cache.remember("plan-performance", ids, new TypeReference<Map<Long, PlanRevenue>>() {}, () -> {
            var planned = items.revenueByPlan(ids).stream().collect(Collectors.toMap(
                    PlanItemRepository.RevenueTotal::getPlanId, PlanItemRepository.RevenueTotal::getRevenue));
            var actual = shipments.factByPlan(ids).stream().collect(Collectors.toMap(
                    ShipmentRepository.PlanTotal::getPlanId, ShipmentRepository.PlanTotal::getRevenue));
            return ids.stream().collect(Collectors.toMap(id -> id, id -> new PlanRevenue(
                    planned.getOrDefault(id, ZERO_REVENUE), actual.getOrDefault(id, ZERO_REVENUE))));
        });
        return approved.stream().map(plan -> new Result(Summary.from(plan, totals.get(plan.getId()).planned()),
                totals.get(plan.getId()).actual())).toList();
    }

    private List<RegionalPlan> visiblePlans(AppUser user, boolean attention) {
        return switch (user.getRole().getCode()) {
            case SALES_HEAD -> attention ? plans.findByStatusOrderByPeriodStartDescIdDesc(PlanStatus.IN_REVIEW)
                    : plans.findAllByOrderByPeriodStartDescIdDesc();
            case ANALYST -> attention ? plans.findByStatusOrderByPeriodStartDescIdDesc(PlanStatus.AWAITING_ANALYSIS)
                    : plans.findAllByOrderByPeriodStartDescIdDesc().stream()
                    .filter(plan -> plan.getStatus() != PlanStatus.DRAFT).toList();
            case MANAGER -> {
                var regionIds = regionScope.accessibleRegions(user).stream().map(Region::getId).toList();
                if (regionIds.isEmpty()) yield List.of();
                var visible = plans.findByAssignedManagerIdAndRegionIdInAndSentToManagerAtIsNotNullOrderByPeriodStartDescIdDesc(
                        user.getId(), regionIds).stream()
                        .filter(plan -> plan.getAnalyticalRecommendation() != null).toList();
                yield attention ? visible.stream()
                        .filter(plan -> awaitingSales(plan) || editable(plan) || plan.getStatus() == PlanStatus.APPROVED)
                        .sorted(Comparator.comparing(plan -> plan.getStatus() == PlanStatus.APPROVED))
                        .toList() : visible;
            }
            default -> throw new AccessDeniedException("Доступ к планам ограничен");
        };
    }

    private List<Summary> summarize(List<RegionalPlan> visible) {
        if (visible.isEmpty()) return List.of();
        var revenue = items.revenueByPlan(visible.stream().map(RegionalPlan::getId).toList()).stream()
                .collect(Collectors.toMap(PlanItemRepository.RevenueTotal::getPlanId, PlanItemRepository.RevenueTotal::getRevenue));
        return visible.stream().map(plan -> Summary.from(plan, revenue.getOrDefault(plan.getId(), BigDecimal.ZERO))).toList();
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public Detail detail(Long id, AppPrincipal actor) {
        var user = account(actor);
        var plan = findPlan(id, false);
        requireAccess(plan, user);
        var head = user.getRole().getCode() == RoleCode.SALES_HEAD;
        var manager = user.getRole().getCode() == RoleCode.MANAGER;
        var onReview = plan.getStatus() == PlanStatus.IN_REVIEW;
        var canEditItems = manager && editable(plan);
        var canAnalyze = user.getRole().getCode() == RoleCode.ANALYST && plan.getStatus() == PlanStatus.AWAITING_ANALYSIS;
        var recommendation = analytics.recommendation(plan);
        var saved = items.findByRegionalPlanIdOrderByProductNameAscIdAsc(id);
        var previous = previousFacts(plan);
        var actual = plan.getStatus() == PlanStatus.APPROVED
                ? cache.remember("plan-actual-products", List.of(plan.getRegion().getId(), plan.getPeriodStart(), plan.getPeriodEnd()),
                    new TypeReference<Facts>() {}, () -> facts(plan, plan.getPeriodStart(), plan.getPeriodEnd())) : null;
        var lines = saved.stream().map(item -> {
            var product = item.getProduct();
            return new Item(product.getId(), product.getSku(), product.getName(), product.getUnit(),
                    item.getPlannedQuantity(), item.getPlannedUnitPrice(), item.getPlannedAmount(),
                    previous.byProduct().getOrDefault(product.getId(), NO_SALES),
                    actual == null ? null : actual.byProduct().getOrDefault(product.getId(), NO_SALES));
        }).toList();
        var revenue = saved.stream().map(PlanItem::getPlannedAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Detail(Summary.from(plan, revenue), plan.getBudgetLimit(), plan.getMaxDiscountPercent(),
                plan.getPlanningComment(), plan.getReviewComment(),
                plan.getApprovedByUser() == null ? null : plan.getApprovedByUser().getFullName(), plan.getApprovedAt(),
                head && canEditParameters(plan), canEditItems, head && onReview, canAnalyze, manager && onReview, false,
                recommendation, lines, canEditItems ? offers(plan, recommendation) : List.of(),
                previous.period(), actual == null ? null : actual.period(), salesSubmission(plan, previous),
                onReview ? checkPlanningParameters(plan, saved.stream().map(item -> new LineInput(item.getProduct().getId(),
                        item.getPlannedQuantity(), item.getPlannedUnitPrice())).toList()) : plan.getPlanningCheck());
    }

    @Transactional(readOnly = true)
    public InternalDataService.StockSnapshot managerStock(Long id, AppPrincipal actor) {
        var manager = requireRole(actor, RoleCode.MANAGER);
        requireAccess(findPlan(id, false), manager);
        return internalData.stockSnapshot();
    }

    @Transactional
    public Summary create(Input input, AppPrincipal actor) {
        var head = requireRole(actor, RoleCode.SALES_HEAD);
        var plan = new RegionalPlan();
        plan.setCreatedByUser(head);
        applyParameters(plan, input);
        plans.saveAndFlush(plan);
        cache.invalidateAfterCommit();
        return Summary.from(plan, BigDecimal.ZERO);
    }

    @Transactional
    public Summary update(Long id, Input input, AppPrincipal actor) {
        var plan = headPlanForUpdate(id, input.version(), actor);
        if (!canEditParameters(plan)) throw invalidStage("Параметры плана недоступны для редактирования");
        applyParameters(plan, input);
        plans.saveAndFlush(plan);
        cache.invalidateAfterCommit();
        return summary(plan);
    }

    @Transactional
    public Summary cancel(Long id, Long version, AppPrincipal actor) {
        var plan = headPlanForUpdate(id, version, actor);
        if (List.of(PlanStatus.APPROVED, PlanStatus.REJECTED, PlanStatus.CANCELLED).contains(plan.getStatus())) {
            throw invalidStage("Отменить можно только активный неутверждённый план");
        }
        plan.setStatus(PlanStatus.CANCELLED);
        plan.setUpdatedAt(Instant.now());
        plans.saveAndFlush(plan);
        cache.invalidateAfterCommit();
        return summary(plan);
    }

    @Transactional
    public void delete(Long id, Long version, AppPrincipal actor) {
        var plan = headPlanForUpdate(id, version, actor);
        if (plan.getStatus() == PlanStatus.APPROVED) throw invalidStage("Утверждённый план защищён от удаления");
        items.deleteForPlan(id);
        plans.delete(plan);
        cache.invalidateAfterCommit();
    }

    // Convert plans created by the former sales-check workflow to analyst tasks.
    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void resumeWaitingPlansOnStartup() {
        if (roles.lockByCode(RoleCode.MANAGER).isEmpty()) return;
        var now = Instant.now();
        for (var plan : plans.findWaitingSalesForUpdate(SALES_WAITING_STATUSES,
                regions.findAll().stream().map(Region::getId).toList())) {
            sendToAnalysis(plan, previousFacts(plan), now);
            if (plan.getAnalyticalRecommendation() == null) plan.setSentToManagerAt(null);
        }
        cache.invalidateAfterCommit();
    }

    private static void sendToAnalysis(RegionalPlan plan, Facts reported, Instant now) {
        plan.setStatus(PlanStatus.AWAITING_ANALYSIS);
        plan.setSalesSubmittedAt(now);
        plan.setSalesShipmentCount(reported.shipmentCount());
        plan.setSalesRevenue(reported.period().revenue());
        plan.setValidationNote(null);
        plan.setPlanningCheck(null);
        plan.setUpdatedAt(now);
    }

    public Estimate previewAnalysis(Long id, PreviewInput input, AppPrincipal actor) {
        var analyst = requireRole(actor, RoleCode.ANALYST);
        var plan = findPlan(id, false);
        requirePendingAnalysis(plan, analyst, input.version());
        return analytics.estimate(plan, input.weights());
    }

    public by.regsales.analytics.WeightSensitivity.Report sensitivity(Long id, PreviewInput input, AppPrincipal actor) {
        var analyst = requireRole(actor, RoleCode.ANALYST);
        var plan = findPlan(id, false);
        requirePendingAnalysis(plan, analyst, input.version());
        return by.regsales.analytics.WeightSensitivity.compare(analytics.requireStatisticsFor(plan), input.weights(), plan.getMaxDiscountPercent());
    }

    @Transactional
    public Summary publishAnalysis(Long id, PublishInput input, AppPrincipal actor) {
        var analyst = requireRole(actor, RoleCode.ANALYST);
        var plan = findPlan(id, true);
        requirePendingAnalysis(plan, analyst, input.version());
        if (!eligibleOnRegion(plan.getAssignedManager(), plan.getRegion().getId())) {
            throw new ApiException(HttpStatus.CONFLICT, "MANAGER_UNAVAILABLE",
                    "Руководителю нужно выбрать менеджера с действующим назначением на регион");
        }
        var recommendation = analytics.publish(plan, input, analyst);
        plan.setAnalyticalRecommendation(recommendation);
        plan.setPurchasingPowerCalculation(recommendation.getPurchasingPowerCalculation());
        var now = Instant.now();
        plan.setStatus(PlanStatus.IN_PROGRESS);
        if (plan.getSentToManagerAt() == null) plan.setSentToManagerAt(now);
        var reported = previousFacts(plan);
        plan.setSalesSubmittedAt(now);
        plan.setSalesShipmentCount(reported.shipmentCount());
        plan.setSalesRevenue(reported.period().revenue());
        plan.setUpdatedAt(now);
        plans.saveAndFlush(plan);
        cache.invalidateAfterCommit();
        return summary(plan);
    }

    @Transactional
    public Summary saveItems(Long id, ItemsInput input, AppPrincipal actor) {
        var plan = managerPlanForUpdate(id, input.version(), actor);
        requireEditable(plan);

        var stored = items.findByRegionalPlanIdOrderByProductNameAscIdAsc(id).stream()
                .collect(Collectors.toMap(item -> item.getProduct().getId(), Function.identity()));
        var productIds = input.items().stream().map(LineInput::productId).filter(Objects::nonNull).distinct().toList();
        var catalog = products.findAllById(productIds).stream().collect(Collectors.toMap(Product::getId, Function.identity()));
        var errors = itemErrors(input.items(), stored, catalog);
        if (input.submit() && input.items().isEmpty()) errors.put("items", "Добавьте хотя бы одну товарную позицию");
        if (input.submit() && errors.isEmpty()) errors.putAll(discountErrors(plan, input.items(), catalog));
        if (!errors.isEmpty()) {
            if (!input.submit()) throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Проверьте позиции плана", errors);
            plan.setStatus(PlanStatus.NEEDS_CORRECTION);
            plan.setValidationNote(String.join("\n", errors.values()));
            plan.setPlanningCheck(null);
            plan.setUpdatedAt(Instant.now());
            plans.saveAndFlush(plan);
            cache.invalidateAfterCommit();
            return summary(plan);
        }

        var changes = input.items().stream().map(line -> {
            var item = stored.remove(line.productId());
            if (item == null) {
                item = new PlanItem();
                item.setRegionalPlan(plan);
                item.setProduct(catalog.get(line.productId()));
            }
            item.setPlannedQuantity(line.plannedQuantity());
            item.setPlannedUnitPrice(line.plannedUnitPrice());
            return item;
        }).toList();
        items.deleteAll(stored.values());
        plan.setStatus(input.submit() ? PlanStatus.IN_REVIEW : PlanStatus.IN_PROGRESS);
        plan.setValidationNote(null);
        if (input.submit()) requireOfficialRecommendation(plan);
        plan.setPlanningCheck(input.submit() ? checkPlanningParameters(plan, input.items()) : null);
        plan.setUpdatedAt(Instant.now());
        items.saveAllAndFlush(changes);
        cache.invalidateAfterCommit();
        return summary(plan);
    }

    @Transactional
    public Summary withdraw(Long id, Long version, AppPrincipal actor) {
        var plan = managerPlanForUpdate(id, version, actor);
        if (plan.getStatus() != PlanStatus.IN_REVIEW) throw invalidStage("Отозвать можно план на согласовании");
        plan.setStatus(PlanStatus.IN_PROGRESS);
        plan.setPlanningCheck(null);
        plan.setUpdatedAt(Instant.now());
        plans.saveAndFlush(plan);
        cache.invalidateAfterCommit();
        return summary(plan);
    }

    @Transactional
    public Summary review(Long id, ReviewInput input, AppPrincipal actor) {
        var head = requireRole(actor, RoleCode.SALES_HEAD);
        var plan = findPlan(id, true);
        checkVersion(plan, input.version());
        if (plan.getStatus() != PlanStatus.IN_REVIEW) throw invalidStage("План должен быть на согласовании");
        requireAnalysis(plan);
        var now = Instant.now();
        if (input.decision() == Decision.APPROVE) {
            var saved = items.findByRegionalPlanIdOrderByProductNameAscIdAsc(id);
            if (saved.isEmpty()) throw fieldError("items", "Для утверждения нужны товарные позиции");
            var lines = saved.stream().map(item -> new LineInput(item.getProduct().getId(),
                    item.getPlannedQuantity(), item.getPlannedUnitPrice())).toList();
            var catalog = saved.stream().map(PlanItem::getProduct).collect(Collectors.toMap(Product::getId, Function.identity()));
            var errors = discountErrors(plan, lines, catalog);
            if (!errors.isEmpty()) throw new ApiException(HttpStatus.CONFLICT, "DISCOUNT_LIMIT",
                    "Верните проект менеджеру. " + String.join(" ", errors.values()), errors);
            var resources = internalData.check(plan, lines);
            if (!resources.issues().isEmpty()) throw new ApiException(HttpStatus.CONFLICT, "PLANNING_LIMITS",
                    "Утверждение недоступно. " + String.join(" ", resources.issues().values()), resources.issues());
            requireOfficialRecommendation(plan);
            plan.setPlanningCheck(checkPlanningParameters(plan, lines));
            if (plan.getTargetRevenue() != null && plannedRevenue(lines).compareTo(plan.getTargetRevenue()) < 0
                    && input.reviewComment() == null) {
                throw fieldError("reviewComment", "Обоснуйте утверждение плана с выручкой ниже цели");
            }
            // Снимок сохраняется атомарно с утверждением, до смены статуса.
            try {
                plan.setApprovedEconomicsSnapshot(json.writeValueAsString(
                        calculateEconomics(plan, lines, catalog)));
            } catch (JsonProcessingException error) {
                throw new IllegalStateException("Не удалось сохранить экономическую оценку плана", error);
            }
            plan.setApprovedAt(now);
            plan.setApprovedByUser(head);
            plan.setStatus(PlanStatus.APPROVED);
        } else {
            if (input.reviewComment() == null) throw fieldError("reviewComment", "Укажите причину решения");
            switch (input.decision()) {
                case RETURN -> plan.setStatus(PlanStatus.REVISION);
                case RETURN_ANALYSIS -> plan.setStatus(PlanStatus.AWAITING_ANALYSIS);
                case REJECT -> plan.setStatus(PlanStatus.REJECTED);
                default -> throw new IllegalStateException("Недопустимое решение о возврате");
            }
            if (input.decision() != Decision.REJECT) plan.setPlanningCheck(null);
        }
        plan.setReviewComment(input.reviewComment());
        plan.setUpdatedAt(now);
        plans.saveAndFlush(plan);
        cache.invalidateAfterCommit();
        return summary(plan);
    }

    private void applyParameters(RegionalPlan plan, Input input) {
        var assigned = plan.getStatus() != PlanStatus.DRAFT;
        boolean identityChanged = plan.getRegion() == null || !plan.getRegion().getId().equals(input.regionId())
                || !Objects.equals(plan.getPeriodStart(), input.periodStart()) || !Objects.equals(plan.getPeriodEnd(), input.periodEnd());
        if (identityChanged) {
            if (assigned) throw invalidStage("Регион и период уже переданного плана закреплены");
            var period = new CalendarPeriod(input.periodStart(), input.periodEnd());
            var region = regions.findById(input.regionId()).filter(Region::isActive)
                    .orElseThrow(() -> fieldError("regionId", "Выберите действующий регион"));
            if (plans.existsByRegionIdAndPeriodStartAndPeriodEndAndStatusNot(region.getId(), period.start(), period.end(), PlanStatus.CANCELLED)) {
                throw new ApiException(HttpStatus.CONFLICT, "PLAN_EXISTS", "План для этого региона и периода уже существует");
            }
            plan.setRegion(region);
            plan.setPeriodStart(period.start());
            plan.setPeriodEnd(period.end());
        }

        var manager = input.managerId() == null ? null : users.findById(input.managerId())
                .filter(user -> eligibleOnRegion(user, input.regionId()))
                .orElseThrow(() -> fieldError("managerId", "Выберите менеджера с действующим назначением на регион"));
        if (manager == null && (input.requestAnalysis() || assigned)) {
            throw fieldError("managerId", "Выберите ответственного менеджера");
        }
        var now = Instant.now();
        plan.setAssignedManager(manager);
        plan.setTargetRevenue(input.targetRevenue());
        plan.setBudgetLimit(input.budgetLimit());
        plan.setMaxDiscountPercent(input.maxDiscountPercent());
        plan.setPlanningComment(input.planningComment());
        plan.setUpdatedAt(now);
        if (input.requestAnalysis() && (!assigned || awaitingSales(plan))) {
            sendToAnalysis(plan, previousFacts(plan), now);
        }
    }

    private boolean eligibleOnRegion(AppUser manager, Long regionId) {
        return manager != null && manager.isActive() && manager.getRole().getCode() == RoleCode.MANAGER
                && assignments.hasActiveAssignment(manager.getId(), regionId, LocalDate.now(MINSK));
    }

    private Map<String, String> itemErrors(List<LineInput> lines, Map<Long, PlanItem> stored, Map<Long, Product> catalog) {
        var seen = new HashSet<Long>();
        var errors = new LinkedHashMap<String, String>();
        for (int index = 0; index < lines.size(); index++) {
            var line = lines.get(index);
            var field = "items[" + index + "]";
            var row = "Строка " + (index + 1) + ". ";
            var violations = validator.validate(line);
            violations.forEach(violation -> errors.putIfAbsent(field + "." + violation.getPropertyPath(), row + violation.getMessage()));
            if (!errors.containsKey(field + ".productId")) {
                var product = catalog.get(line.productId());
                if (!seen.add(line.productId())) {
                    errors.put(field + ".productId", row + "Товар уже есть в плане");
                } else if (product == null || (!product.isActive() && !stored.containsKey(product.getId()))) {
                    errors.put(field + ".productId", row + "Выберите товар из действующего каталога");
                }
            }
            if (violations.isEmpty() && line.plannedQuantity().multiply(line.plannedUnitPrice()).setScale(2, RoundingMode.HALF_UP).precision() > 18) {
                errors.put(field + ".plannedUnitPrice", row + "Сумма строки превышает допустимое значение");
            }
        }
        return errors;
    }

    public PlanEconomics.Report economics(Long id, EconomicsInput input, AppPrincipal actor) {
        var user = account(actor);
        var plan = findPlan(id, false);
        requireAccess(plan, user);
        checkVersion(plan, input.version());
        if (plan.getStatus() == PlanStatus.APPROVED) {
            if (input.items() != null) requireEditable(plan);
            if (plan.getApprovedEconomicsSnapshot() == null) {
                throw new ApiException(HttpStatus.CONFLICT, "PLAN_ECONOMICS_NOT_SAVED",
                        "Этот план утверждён до введения фиксации экономической оценки. Исторические затраты и валовой результат не сохранены. Плановые цены и выручка зафиксированы.");
            }
            try {
                return json.readValue(plan.getApprovedEconomicsSnapshot(), PlanEconomics.Report.class);
            } catch (JsonProcessingException error) {
                throw new IllegalStateException("Не удалось прочитать сохранённую экономическую оценку плана", error);
            }
        }
        var saved = items.findByRegionalPlanIdOrderByProductNameAscIdAsc(id);
        var lines = input.items();
        if (lines == null) {
            lines = saved.stream().map(item -> new LineInput(item.getProduct().getId(), item.getPlannedQuantity(), item.getPlannedUnitPrice())).toList();
        } else {
            if (user.getRole().getCode() != RoleCode.MANAGER) throw new AccessDeniedException("Проект позиций доступен менеджеру");
            requireEditable(plan);
        }
        if (lines.isEmpty()) throw fieldError("items", "Добавьте позиции для оценки");
        var ids = lines.stream().map(LineInput::productId).toList();
        var catalog = products.findAllById(ids).stream().collect(Collectors.toMap(Product::getId, Function.identity()));
        var stored = saved.stream().collect(Collectors.toMap(item -> item.getProduct().getId(), Function.identity()));
        var errors = itemErrors(lines, stored, catalog);
        if (!errors.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Проверьте позиции плана", errors);
        return calculateEconomics(plan, lines, catalog);
    }

    private PlanEconomics.Report calculateEconomics(RegionalPlan plan, List<LineInput> lines, Map<Long, Product> catalog) {
        var ids = lines.stream().map(LineInput::productId).toList();
        var costs = internalData.applicableCosts(ids, plan.getPeriodStart());
        var history = applicablePrices(ids, plan.getPeriodStart());
        var recommendation = analytics.recommendation(plan);
        var inputs = lines.stream().map(line -> {
            var product = catalog.get(line.productId());
            var offer = offer(plan, recommendation, product, history.get(product.getId()));
            var cost = costs.get(product.getId());
            return new PlanEconomics.Input(product.getSku(), line.plannedQuantity(), line.plannedUnitPrice(),
                    cost == null ? null : cost.getUnitCost(), offer.unitPrice(), offer.suggestedUnitPrice());
        }).toList();
        return PlanEconomics.calculate(inputs, plan.getTargetRevenue());
    }

    private List<Offer> offers(RegionalPlan plan, Recommendation recommendation) {
        var active = products.findAllByActiveTrueOrderByNameAsc();
        if (active.isEmpty()) return List.of();
        var byProduct = applicablePrices(active.stream().map(Product::getId).toList(), plan.getPeriodStart());
        return active.stream().map(product -> offer(plan, recommendation, product, byProduct.get(product.getId()))).toList();
    }

    private Offer offer(RegionalPlan plan, Recommendation recommendation, Product product, ProductPrice price) {
        var base = price == null ? product.getCurrentPrice() : price.getUnitPrice();
        var suggested = recommendation == null || recommendation.publication().source() == by.regsales.analytics.AnalyticsDtos.Source.TRAINING ? null : PurchasingPowerCalculator.suggestedPrice(
                base, recommendation.priceAdjustmentPercent(), plan.getMaxDiscountPercent());
        return new Offer(product.getId(), product.getSku(), product.getName(), product.getUnit(), base,
                price != null, price == null ? null : price.getPriceListCode(), suggested);
    }

    private Map<Long, ProductPrice> applicablePrices(Collection<Long> productIds, LocalDate date) {
        return prices.intersecting(productIds, date, date).stream()
                .collect(Collectors.toMap(price -> price.getProduct().getId(), Function.identity(),
                        (left, right) -> left.getValidFrom().isAfter(right.getValidFrom()) ? left : right));
    }

    private Map<String, String> discountErrors(RegionalPlan plan, List<LineInput> lines, Map<Long, Product> catalog) {
        if (plan.getMaxDiscountPercent() == null) return Map.of();
        var prices = applicablePrices(catalog.keySet(), plan.getPeriodStart());
        var multiplier = BigDecimal.ONE.subtract(plan.getMaxDiscountPercent().movePointLeft(2));
        var errors = new LinkedHashMap<String, String>();
        for (int i = 0; i < lines.size(); i++) {
            var line = lines.get(i);
            var product = catalog.get(line.productId());
            var price = prices.get(line.productId());
            var base = price == null ? product.getCurrentPrice() : price.getUnitPrice();
            var minimum = base.multiply(multiplier).setScale(2, RoundingMode.CEILING);
            if (line.plannedUnitPrice().compareTo(minimum) < 0) {
                errors.put("items[" + i + "].plannedUnitPrice", product.getSku() + " — превышена максимальная скидка. Минимальная цена "
                        + minimum.toPlainString() + " BYN.");
            }
        }
        return errors;
    }

    private static BigDecimal plannedRevenue(List<LineInput> lines) {
        return lines.stream().map(line -> line.plannedQuantity().multiply(line.plannedUnitPrice()).setScale(2, RoundingMode.HALF_UP))
                .reduce(ZERO_REVENUE, BigDecimal::add);
    }

    private void requireOfficialRecommendation(RegionalPlan plan) {
        var recommendation = analytics.recommendation(plan);
        if (recommendation != null && recommendation.publication().source() == by.regsales.analytics.AnalyticsDtos.Source.TRAINING) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PLAN_TRAINING_ANALYSIS",
                    "В плане сохранена архивная рекомендация без официального набора показателей. Руководителю нужно вернуть план аналитику для расчёта по официальному набору Белстата.");
        }
    }

    private String checkPlanningParameters(RegionalPlan plan, List<LineInput> lines) {
        var notes = new ArrayList<String>();
        var revenue = plannedRevenue(lines);
        if (plan.getTargetRevenue() != null) {
            var gap = plan.getTargetRevenue().subtract(revenue);
            notes.add(gap.signum() > 0 ? "Выручка ниже цели на " + gap.toPlainString() + " BYN." : "Цель по выручке достигнута.");
        }
        if (plan.getMaxDiscountPercent() != null) notes.add("Предельная скидка соблюдена.");
        notes.addAll(internalData.check(plan, lines).notes());
        return String.join("\n", notes);
    }

    private Facts previousFacts(RegionalPlan plan) {
        return facts(plan, CalendarPeriod.precedingStart(plan.getPeriodStart(), plan.getPeriodEnd()), plan.getPeriodStart().minusDays(1));
    }

    private static SalesSubmission salesSubmission(RegionalPlan plan, Facts previous) {
        if (plan.getStatus() == PlanStatus.DRAFT) return null;
        if (plan.getAnalyticalRecommendation() == null || plan.getSalesSubmittedAt() == null) {
            return new SalesSubmission(previous.period(), previous.shipmentCount(), null);
        }
        var period = new SalesPeriod(previous.period().from(), previous.period().to(), plan.getSalesRevenue());
        return new SalesSubmission(period, plan.getSalesShipmentCount(), plan.getSalesSubmittedAt());
    }

    private Facts facts(RegionalPlan plan, LocalDate from, LocalDate to) {
        var totals = shipments.factByProduct(plan.getRegion().getId(), from, to);
        var revenue = totals.stream().map(ShipmentRepository.ProductTotal::getRevenue).reduce(ZERO_REVENUE, BigDecimal::add);
        var byProduct = totals.stream().collect(Collectors.toMap(ShipmentRepository.ProductTotal::getProductId,
                total -> new Sales(total.getQuantity(), total.getRevenue())));
        var shipmentCount = totals.stream().mapToLong(ShipmentRepository.ProductTotal::getShipmentCount).sum();
        return new Facts(new SalesPeriod(from, to, revenue), byProduct, shipmentCount);
    }

    private Summary summary(RegionalPlan plan) {
        var totals = items.revenueByPlan(List.of(plan.getId()));
        return Summary.from(plan, totals.isEmpty() ? BigDecimal.ZERO : totals.getFirst().getRevenue());
    }

    private AppUser account(AppPrincipal actor) {
        if (actor == null) throw new AccessDeniedException("Войдите в систему");
        var user = users.findById(actor.getId()).orElse(null);
        if (user == null || !user.isActive() || user.getSessionVersion() != actor.getSessionVersion()) {
            throw new AccessDeniedException("Учётная запись недоступна");
        }
        var role = user.getRole().getCode();
        if (role == RoleCode.ADMIN) throw new AccessDeniedException("Доступ к планам ограничен");
        return user;
    }

    private AppUser requireRole(AppPrincipal actor, RoleCode expected) {
        var user = account(actor);
        if (user.getRole().getCode() != expected) throw new AccessDeniedException("Недостаточно прав для работы с планом");
        return user;
    }

    private void requireAccess(RegionalPlan plan, AppUser user) {
        if (user.getRole().getCode() == RoleCode.SALES_HEAD) return;
        if (user.getRole().getCode() == RoleCode.ANALYST) {
            if (plan.getStatus() != PlanStatus.DRAFT) return;
            throw notFound();
        }
        if (plan.getAnalyticalRecommendation() == null || plan.getSentToManagerAt() == null || plan.getAssignedManager() == null
                || !plan.getAssignedManager().getId().equals(user.getId())) throw notFound();
        regionScope.requireRegionAccess(user, plan.getRegion().getId());
    }

    private RegionalPlan findPlan(Long id, boolean lock) {
        return (lock ? plans.findForUpdate(id) : plans.findById(id)).orElseThrow(PlanService::notFound);
    }

    private RegionalPlan headPlanForUpdate(Long id, Long version, AppPrincipal actor) {
        requireRole(actor, RoleCode.SALES_HEAD);
        var plan = findPlan(id, true);
        checkVersion(plan, version);
        return plan;
    }

    private RegionalPlan managerPlanForUpdate(Long id, Long version, AppPrincipal actor) {
        var manager = requireRole(actor, RoleCode.MANAGER);
        var plan = findPlan(id, true);
        requireAccess(plan, manager);
        checkVersion(plan, version);
        return plan;
    }

    private static boolean editable(RegionalPlan plan) {
        return switch (plan.getStatus()) {
            case IN_PROGRESS, NEEDS_CORRECTION, REVISION -> true;
            default -> false;
        };
    }

    private static boolean awaitingSales(RegionalPlan plan) {
        return SALES_WAITING_STATUSES.contains(plan.getStatus());
    }

    private static boolean canEditParameters(RegionalPlan plan) {
        return editable(plan) || awaitingSales(plan) || plan.getStatus() == PlanStatus.DRAFT || plan.getStatus() == PlanStatus.AWAITING_ANALYSIS;
    }

    private void requirePendingAnalysis(RegionalPlan plan, AppUser analyst, Long version) {
        requireAccess(plan, analyst);
        checkVersion(plan, version);
        if (plan.getStatus() != PlanStatus.AWAITING_ANALYSIS) {
            throw invalidStage("Анализ доступен после передачи задания руководителем");
        }
    }

    private static void requireEditable(RegionalPlan plan) {
        if (!editable(plan)) throw invalidStage("Позиции плана недоступны для редактирования");
        requireAnalysis(plan);
    }

    private static void requireAnalysis(RegionalPlan plan) {
        if (plan.getAnalyticalRecommendation() == null) {
            throw invalidStage("Для работы с проектом нужна рекомендация аналитика");
        }
    }

    private static void checkVersion(RegionalPlan plan, Long version) {
        if (version == null || version != plan.getVersion()) {
            throw new ApiException(HttpStatus.CONFLICT, "PLAN_CHANGED", "План изменился. Обновите карточку и повторите действие");
        }
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "PLAN_NOT_FOUND", "План не найден");
    }

    private static ApiException invalidStage(String message) {
        return new ApiException(HttpStatus.CONFLICT, "PLAN_STAGE", message);
    }

    private static ApiException fieldError(String field, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Проверьте заполнение плана", Map.of(field, message));
    }

    private record PlanRevenue(BigDecimal planned, BigDecimal actual) {}

    private record Facts(SalesPeriod period, Map<Long, Sales> byProduct, long shipmentCount) {}
}
