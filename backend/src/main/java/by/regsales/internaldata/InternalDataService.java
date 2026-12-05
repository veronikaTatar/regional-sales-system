package by.regsales.internaldata;

import by.regsales.common.ApiException;
import by.regsales.domain.*;
import by.regsales.planning.PlanDtos.LineInput;
import by.regsales.repository.*;
import by.regsales.security.AppPrincipal;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service @RequiredArgsConstructor @Transactional(readOnly = true)
public class InternalDataService {
    private final ProductCostRepository costs;
    private final StockBalanceRepository stocks;
    private final InternalDataImportRepository imports;
    private final ProductRepository products;
    private final AppUserRepository users;
    private final RoleRepository roles;
    private final InternalDataWorkbook workbook;
    private static final ZoneId MINSK = ZoneId.of("Europe/Minsk");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.uuuu");
    private static final BigDecimal ZERO = new BigDecimal("0.00");

    public record CostView(String sku, String name, String unit,
                           @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal unitCost, LocalDate validFrom) {}
    public record StockView(String warehouse, String sku, String name, String unit,
                            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal quantity,
                            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal reservedQuantity,
                            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal availableQuantity) {}
    public record ImportView(Long id, String kind, String filename, Instant importedAt, String importedBy, int rowCount, LocalDate snapshotDate) {}
    public record Overview(List<CostView> costs, LocalDate stockDate, List<StockView> stocks, List<ImportView> history) {}
    public record ImportResult(int rows, LocalDate stockDate) {}
    public record Check(BigDecimal totalCost, LocalDate stockDate, List<String> notes, Map<String, String> issues) {}
    public record ProductStock(Long productId, String warehouse,
                               @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal quantity,
                               @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal reservedQuantity,
                               @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal availableQuantity) {}
    public record StockSnapshot(LocalDate stockDate, List<ProductStock> stocks) {}

    public StockSnapshot stockSnapshot() {
        var date = stocks.latestDate(LocalDate.now(MINSK)).orElse(null);
        if (date == null) return new StockSnapshot(null, List.of());
        var rows = stocks.findBySnapshotDateOrderByWarehouseAscProductSkuAsc(date).stream()
                .map(s -> new ProductStock(s.getProduct().getId(), s.getWarehouse(), s.getQuantity(),
                        s.getReservedQuantity(), s.getQuantity().subtract(s.getReservedQuantity()))).toList();
        return new StockSnapshot(date, rows);
    }

    public Overview overview(AppPrincipal actor) {
        admin(actor);
        var stockDate = stocks.latestDate(LocalDate.now(MINSK)).orElse(null);
        var costRows = costs.findAllByOrderByValidFromDescProductSkuAsc().stream().map(c -> new CostView(c.getProduct().getSku(),
                c.getProduct().getName(), c.getProduct().getUnit(), c.getUnitCost(), c.getValidFrom())).toList();
        var stockRows = stockDate == null ? List.<StockView>of() : stocks.findBySnapshotDateOrderByWarehouseAscProductSkuAsc(stockDate).stream()
                .map(s -> new StockView(s.getWarehouse(), s.getProduct().getSku(), s.getProduct().getName(), s.getProduct().getUnit(),
                        s.getQuantity(), s.getReservedQuantity(), s.getQuantity().subtract(s.getReservedQuantity()))).toList();
        var history = imports.findTop20ByOrderByImportedAtDescIdDesc().stream().map(i -> new ImportView(i.getId(), i.getKind(), i.getFilename(),
                i.getImportedAt(), i.getImportedBy().getFullName(), i.getRowCount(), i.getSnapshotDate())).toList();
        return new Overview(costRows, stockDate, stockRows, history);
    }

    @Transactional
    public ImportResult importCosts(MultipartFile file, AppPrincipal actor) {
        var admin = admin(actor);
        var rows = workbook.costs(file);
        var catalog = catalog(rows.stream().map(InternalDataWorkbook.CostRow::sku).toList());
        validateSkus(rows.stream().map(row -> Map.entry(row.number(), row.sku())).toList(), catalog);
        lockImports();
        for (var row : rows) {
            var product = catalog.get(key(row.sku()));
            var cost = costs.findByProductIdAndValidFrom(product.getId(), row.date()).orElseGet(ProductCost::new);
            cost.setProduct(product); cost.setUnitCost(row.cost()); cost.setValidFrom(row.date()); costs.save(cost);
        }
        audit(file, admin, "COSTS", rows.size(), null);
        costs.flush();
        return new ImportResult(rows.size(), null);
    }

    @Transactional
    public ImportResult importStocks(MultipartFile file, AppPrincipal actor) {
        var admin = admin(actor);
        var rows = workbook.stocks(file);
        var catalog = catalog(rows.stream().map(InternalDataWorkbook.StockRow::sku).toList());
        validateSkus(rows.stream().map(row -> Map.entry(row.number(), row.sku())).toList(), catalog);
        lockImports();
        var date = rows.getFirst().date();
        stocks.deleteSnapshot(date);
        for (var row : rows) {
            var stock = new StockBalance(); stock.setProduct(catalog.get(key(row.sku()))); stock.setSnapshotDate(date);
            stock.setWarehouse(row.warehouse()); stock.setQuantity(row.quantity()); stock.setReservedQuantity(row.reserved());
            stocks.save(stock);
        }
        audit(file, admin, "STOCKS", rows.size(), date);
        stocks.flush();
        return new ImportResult(rows.size(), date);
    }

    public Map<Long, ProductCost> applicableCosts(Collection<Long> ids, LocalDate date) {
        return ids.isEmpty() ? Map.<Long, ProductCost>of() : costs.findByProductIdInAndValidFromLessThanEqual(ids, date).stream()
                .collect(Collectors.toMap(c -> c.getProduct().getId(), Function.identity(), (a, b) -> a.getValidFrom().isAfter(b.getValidFrom()) ? a : b));
    }

    /** Read-only control against the imported stock snapshot; it does not book or reserve goods. */
    public Check check(RegionalPlan plan, List<LineInput> lines) {
        var ids = lines.stream().map(LineInput::productId).toList();
        var catalog = products.findAllById(ids).stream().collect(Collectors.toMap(Product::getId, Function.identity()));
        var applicableCosts = applicableCosts(ids, plan.getPeriodStart());
        var date = stocks.latestDate(LocalDate.now(MINSK)).orElse(null);
        var balances = date == null ? List.<StockBalance>of() : stocks.findBySnapshotDateOrderByWarehouseAscProductSkuAsc(date);
        var available = new HashMap<Long, BigDecimal>();
        for (var row : balances) available.merge(row.getProduct().getId(), row.getQuantity().subtract(row.getReservedQuantity()), BigDecimal::add);
        var notes = new ArrayList<String>();
        var issues = new LinkedHashMap<String, String>();
        var total = ZERO;
        boolean completeCosts = true;
        for (var line : lines) {
            var product = catalog.get(line.productId());
            var label = product.getSku();
            var cost = applicableCosts.get(line.productId());
            if (cost == null) {
                completeCosts = false;
                if (plan.getBudgetLimit() != null) issues.put("cost." + product.getId(), label + " — нет себестоимости, действующей на " + DATE.format(plan.getPeriodStart()) + ". Администратору нужно импортировать данные.");
            } else total = total.add(by.regsales.planning.PlanEconomics.amount(line.plannedQuantity(), cost.getUnitCost()));
            if (date != null) {
                var free = available.get(line.productId());
                if (free == null) issues.put("stock." + product.getId(), label + " — отсутствует в срезе остатков от " + DATE.format(date) + ". Отсутствующая строка не считается нулевым остатком.");
                else if (free.compareTo(line.plannedQuantity()) < 0) issues.put("stock." + product.getId(), label + " — требуется " + number(line.plannedQuantity()) + " " + product.getUnit()
                        + ", свободно " + number(free) + " " + product.getUnit() + ", не хватает " + number(line.plannedQuantity().subtract(free)) + " " + product.getUnit() + ".");
            }
        }
        if (plan.getBudgetLimit() == null) notes.add("Лимит затрат не задан — сравнение с бюджетом не выполняется.");
        if (completeCosts) {
            notes.add("Плановые затраты по себестоимости без НДС: " + total.toPlainString() + " BYN (на " + DATE.format(plan.getPeriodStart()) + ").");
            if (plan.getBudgetLimit() != null) {
                var excess = total.subtract(plan.getBudgetLimit());
                if (excess.signum() > 0) issues.put("budgetLimit", "Лимит затрат " + plan.getBudgetLimit().setScale(2).toPlainString() + " BYN превышен на " + excess.toPlainString() + " BYN.");
                else notes.add("Лимит затрат соблюдён. Остаток бюджета: " + excess.negate().toPlainString() + " BYN.");
            }
        } else notes.add("Плановые затраты не рассчитаны полностью: отсутствует себестоимость отдельных товаров.");
        if (date == null) issues.put("stocks", "Складские остатки не загружены. Администратору нужно импортировать срез остатков.");
        else {
            if (issues.keySet().stream().noneMatch(k -> k.startsWith("stock."))) notes.add("Товаров достаточно по срезу на " + DATE.format(date) + ".");
        }
        notes.addAll(issues.values().stream().limit(30).toList());
        if (issues.size() > 30) notes.add("Ещё замечаний: " + (issues.size() - 30) + ". Проверьте остальные позиции плана.");
        return new Check(completeCosts ? total : null, date, List.copyOf(notes), Collections.unmodifiableMap(issues));
    }

    private AppUser admin(AppPrincipal actor) {
        if (actor == null) throw new AccessDeniedException("Войдите в систему");
        var user = users.findById(actor.getId()).orElseThrow(() -> new AccessDeniedException("Нет доступа"));
        if (!user.isActive() || user.getSessionVersion() != actor.getSessionVersion() || user.getRole().getCode() != RoleCode.ADMIN) throw new AccessDeniedException("Импорт внутренних данных доступен администратору");
        return user;
    }
    private void lockImports() { roles.lockByCode(RoleCode.ADMIN).orElseThrow(); }
    private Map<String, Product> catalog(List<String> skus) {
        var requested = skus.stream().map(InternalDataService::key).collect(Collectors.toSet());
        return products.findAll().stream().filter(p -> requested.contains(key(p.getSku())))
                .collect(Collectors.toMap(p -> key(p.getSku()), Function.identity()));
    }
    private void validateSkus(List<Map.Entry<Integer, String>> rows, Map<String, Product> catalog) {
        var errors = new LinkedHashMap<String, String>();
        for (var row : rows) if (!catalog.containsKey(key(row.getValue()))) {
            errors.put("Строка " + row.getKey() + " · Артикул", "Артикул «" + row.getValue() + "» не найден в каталоге. Сначала импортируйте номенклатуру.");
            if (errors.size() >= 50) break;
        }
        if (!errors.isEmpty()) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "UNKNOWN_SKU", "Данные не загружены: есть неизвестные артикулы", errors);
    }
    private void audit(MultipartFile file, AppUser admin, String kind, int count, LocalDate date) {
        var log = new InternalDataImport(); log.setKind(kind);
        var filename = Objects.requireNonNullElse(file.getOriginalFilename(), "import.xlsx").replace('\\', '/');
        filename = filename.substring(filename.lastIndexOf('/') + 1);
        log.setFilename(filename.substring(0, Math.min(255, filename.length())));
        log.setImportedAt(Instant.now()); log.setImportedBy(admin); log.setRowCount(count); log.setSnapshotDate(date); imports.save(log);
    }
    private static String key(String sku) { return sku.toUpperCase(Locale.ROOT); }
    private static String number(BigDecimal value) { return value.stripTrailingZeros().toPlainString(); }
}
