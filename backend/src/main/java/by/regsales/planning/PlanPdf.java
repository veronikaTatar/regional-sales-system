package by.regsales.planning;

import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.io.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static by.regsales.planning.PlanDtos.*;

@Component
public class PlanPdf {
    private static final ZoneId ZONE = ZoneId.of("Europe/Minsk");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZONE);
    private static final Color NAVY = new Color(25, 49, 61), TEAL = new Color(13, 142, 126),
            MUTED = new Color(91, 113, 126), PALE = new Color(240, 246, 246), RULE = new Color(220, 230, 233);

    public byte[] render(Detail data) {
        try (var doc = new PDDocument();
             var regular = getClass().getResourceAsStream("/fonts/LiberationSans-Regular.ttf");
             var bold = getClass().getResourceAsStream("/fonts/LiberationSans-Bold.ttf");
             var output = new ByteArrayOutputStream()) {
            var font = PDType0Font.load(doc, regular);
            var strong = PDType0Font.load(doc, bold);
            var generated = Instant.now();
            var plan = data.plan();
            doc.getDocumentInformation().setTitle("Утверждённый региональный план № " + plan.id());
            try (var w = new Layout(doc, font, strong, plan, generated)) {
                w.heading("Параметры задания");
                w.row("Ответственный менеджер", plan.manager() == null ? "Не назначен" : plan.manager().name());
                w.row("Целевая выручка", money(plan.targetRevenue()) + " BYN");
                w.row("Лимит затрат", data.budgetLimit() == null ? "Не задан" : money(data.budgetLimit()) + " BYN");
                w.row("Максимальная скидка", data.maxDiscountPercent() == null ? "Не задана" : number(data.maxDiscountPercent(), 2) + " %");
                w.heading("Плановые показатели");
                var target = plan.targetRevenue();
                String goal = target == null || target.signum() == 0 ? "—" : number(plan.plannedRevenue().multiply(BigDecimal.valueOf(100)).divide(target, 1, RoundingMode.HALF_UP), 1) + " %";
                w.metrics(new String[]{"Выручка по плану, BYN", "Достижение цели", "Товарных позиций"},
                        new String[]{money(plan.plannedRevenue()), goal, String.valueOf(data.items().size())});
                w.heading("Товарные позиции");
                w.paragraph("Количество указано в единицах товара. Цены и суммы — BYN без НДС.", 10, false, MUTED);
                w.table(data.items());
                w.row("ИТОГО ПО ПЛАНУ", money(plan.plannedRevenue()) + " BYN");
                if (data.actual() != null) {
                    w.heading("Фактические продажи за период плана");
                    boolean ongoing = LocalDate.now(ZONE).isBefore(plan.periodEnd());
                    w.paragraph((ongoing ? "Промежуточные итоги" : "Итоги по зарегистрированным отгрузкам")
                            + " на " + TIME.format(generated) + " (Минск).", 10, false, MUTED);
                    var actual = data.actual().revenue();
                    var percent = plan.plannedRevenue().signum() == 0 ? "Не рассчитывается" : number(actual.multiply(BigDecimal.valueOf(100))
                            .divide(plan.plannedRevenue(), 1, RoundingMode.HALF_UP), 1) + " %";
                    w.metrics(new String[]{"Факт, BYN", "Отклонение, BYN", "Выполнение плана"},
                            new String[]{money(actual), money(actual.subtract(plan.plannedRevenue())), percent});
                    w.paragraph("Факт учитывает все отгрузки региона за выбранный период, включая товары вне позиций плана.", 9, false, MUTED);
                }
                if (data.planningComment() != null) { w.heading("Комментарий к заданию"); w.paragraph(data.planningComment(), 10, false, NAVY); }
                if (data.recommendation() != null) {
                    w.heading("Рекомендация аналитика");
                    var p = data.recommendation().publication();
                    w.paragraph(p.author() + " · " + TIME.format(p.publishedAt()), 9, false, MUTED);
                    w.paragraph(p.text(), 10, false, NAVY);
                }
                w.heading("Согласование");
                w.row("Статус", "Утверждён");
                w.row("Утвердил", data.approvedBy() == null ? "Не указан" : data.approvedBy());
                w.row("Дата утверждения", data.approvedAt() == null ? "Не указана" : TIME.format(data.approvedAt()) + " (Минск)");
                if (data.reviewComment() != null) w.paragraph("Решение руководителя: " + data.reviewComment(), 10, false, NAVY);
                w.paragraph("Документ сформирован информационной системой. Сведения об утверждении не являются электронной подписью.", 9, false, MUTED);
            }
            // Number every page after pagination is complete.
            for (int i = 0; i < doc.getNumberOfPages(); i++) {
                try (var stream = new PDPageContentStream(doc, doc.getPage(i), PDPageContentStream.AppendMode.APPEND, true, true)) {
                    Layout.draw(stream, font, "Страница " + (i + 1) + " из " + doc.getNumberOfPages(), 435, 25, 9, MUTED);
                }
            }
            doc.save(output); return output.toByteArray();
        } catch (IOException e) { throw new UncheckedIOException("Не удалось сформировать PDF плана", e); }
    }

    private static String money(BigDecimal n) {
        if (n == null) return "—";
        var f = NumberFormat.getNumberInstance(Locale.forLanguageTag("ru-BY")); f.setMinimumFractionDigits(2); f.setMaximumFractionDigits(2);
        return f.format(n);
    }
    private static String number(BigDecimal n, int decimals) {
        var f = NumberFormat.getNumberInstance(Locale.forLanguageTag("ru-BY")); f.setMaximumFractionDigits(decimals); return f.format(n);
    }

    private static class Layout implements AutoCloseable {
        private final PDDocument doc;
        private final PDType0Font font, bold;
        private final Summary plan;
        private final Instant generated;
        private PDPageContentStream stream;
        private float y;
        private static final float LEFT = 42, WIDTH = PDRectangle.A4.getWidth() - 84;
        private static final float[] COLS = {250, 65, 90, WIDTH - 405};

        Layout(PDDocument doc, PDType0Font font, PDType0Font bold, Summary plan, Instant generated) throws IOException {
            this.doc = doc; this.font = font; this.bold = bold; this.plan = plan; this.generated = generated; page();
        }
        void page() throws IOException {
            if (stream != null) stream.close();
            var page = new PDPage(PDRectangle.A4); doc.addPage(page); stream = new PDPageContentStream(doc,page);
            fill(0, PDRectangle.A4.getHeight()-133, PDRectangle.A4.getWidth(), 133, NAVY);
            draw(stream, bold, "РЕГИОН / УПРАВЛЕНИЕ СБЫТОМ", LEFT, 805, 10, Color.WHITE);
            draw(stream, font, "Утверждённый региональный план № " + plan.id(), LEFT, 779, 12, Color.WHITE);
            draw(stream, bold, plan.regionName(), LEFT, 752, 19, Color.WHITE);
            draw(stream, font, DATE.format(plan.periodStart()) + " — " + DATE.format(plan.periodEnd()), LEFT, 730, 11, Color.WHITE);
            draw(stream, font, "Сформирован: " + TIME.format(generated) + " (Минск)", LEFT, 25, 8, MUTED);
            y = 685;
        }
        boolean ensure(float height) throws IOException { if (y-height < 55) { page(); return true; } return false; }
        void heading(String title) throws IOException {
            ensure(68); y -= 8; draw(stream,bold,title,LEFT,y,13,TEAL); y -= 13;
            stream.setStrokingColor(RULE); stream.moveTo(LEFT,y); stream.lineTo(LEFT+WIDTH,y); stream.stroke(); y -= 18;
        }
        void row(String label, String value) throws IOException {
            var lines = wrap(value, font, 11, WIDTH-200); float height = Math.max(25,lines.size()*15+8); ensure(height);
            draw(stream,font,label,LEFT,y,10,MUTED);
            for (int i=0;i<lines.size();i++) draw(stream,bold,lines.get(i),LEFT+200,y-i*15,11,NAVY);
            y -= height;
        }
        void metrics(String[] labels, String[] values) throws IOException {
            // Wrapping keeps unusually large monetary values inside their tile.
            float tileWidth = (WIDTH-16)/3;
            var wrapped = new ArrayList<java.util.List<String>>(); int maxLines=1;
            for (var value : values) { var lines=wrap(value,bold,15,tileWidth-20); wrapped.add(lines); maxLines=Math.max(maxLines,lines.size()); }
            float height=45+maxLines*19; ensure(height+12);
            for (int i=0;i<3;i++) {
                float x=LEFT+i*(tileWidth+8); fill(x,y-height,tileWidth,height,PALE);
                draw(stream,font,labels[i],x+10,y-18,9,MUTED);
                for (int j=0;j<wrapped.get(i).size();j++) draw(stream,bold,wrapped.get(i).get(j),x+10,y-42-j*19,15,NAVY);
            }
            y-=height+14;
        }
        void paragraph(String text, float size, boolean strong, Color color) throws IOException {
            var face=strong?bold:font;
            for (var line : wrap(text,face,size,WIDTH)) { ensure(size+5); draw(stream,face,line,LEFT,y,size,color); y-=size+5; }
            y-=8;
        }
        void tableHead() throws IOException {
            ensure(30); fill(LEFT,y-23,WIDTH,26,PALE);
            String[] labels={"Товар / артикул", "Количество", "Цена, BYN", "Сумма, BYN"}; float x=LEFT;
            for(int i=0;i<4;i++){ draw(stream,bold,labels[i],x+7,y-13,9,MUTED); x+=COLS[i]; }
            y-=29;
        }
        void table(java.util.List<Item> items) throws IOException {
            ensure(80); tableHead(); int index=0;
            for (var item : items) {
                var cells=java.util.List.of(wrap(item.name()+"\n"+item.sku(),font,10,COLS[0]-14),
                        wrap(number(item.plannedQuantity(),3)+" "+item.unit(),font,9,COLS[1]-14),
                        wrap(money(item.plannedUnitPrice()),font,10,COLS[2]-14),
                        wrap(money(item.plannedAmount()),bold,10,COLS[3]-14));
                float height=cells.stream().mapToInt(java.util.List::size).max().orElse(1)*14+14;
                if(ensure(height+8))tableHead();
                if(index++%2==1)fill(LEFT,y-height+5,WIDTH,height,PALE);
                float x=LEFT;
                for(int i=0;i<4;i++) {
                    var face=i==3?bold:font;
                    for(int j=0;j<cells.get(i).size();j++) {
                        var line=cells.get(i).get(j); float size=i==1?9:10;
                        float tx=i==0?x+7:x+COLS[i]-7-face.getStringWidth(line)/1000*size;
                        draw(stream,face,line,tx,y-9-j*14,size,NAVY);
                    }
                    x+=COLS[i];
                }
                y-=height;
            }
            y-=12;
        }
        private java.util.List<String> wrap(String text, PDType0Font face, float size, float width) throws IOException {
            var lines=new ArrayList<String>();
            for (var paragraph : (text==null?"—":text).split("\\R",-1)) {
                String line="";
                for(var word : paragraph.split("\\s+")) {
                    String safe=safe(word,face);
                    String next=line.isEmpty()?safe:line+" "+safe;
                    if(face.getStringWidth(next)/1000*size<=width) {line=next;continue;}
                    if(!line.isEmpty()){lines.add(line);line="";}
                    for(int cp:safe.codePoints().toArray()){
                        String ch=new String(Character.toChars(cp));
                        if(!line.isEmpty()&&face.getStringWidth(line+ch)/1000*size>width){lines.add(line);line="";}
                        line+=ch;
                    }
                }
                lines.add(line);
            }
            return lines;
        }
        static String safe(String text, PDType0Font face) throws IOException {
            var result=new StringBuilder();
            for(int cp:text.codePoints().toArray()) {
                var ch=Character.isWhitespace(cp)?" ":new String(Character.toChars(cp));
                try { face.encode(ch); result.append(ch); }
                catch (IllegalArgumentException unsupported) { result.append('?'); }
            }
            return result.toString();
        }
        static void draw(PDPageContentStream stream, PDType0Font face, String text, float x, float baseline, float size, Color color) throws IOException {
            stream.setNonStrokingColor(color);stream.beginText();stream.setFont(face,size);stream.newLineAtOffset(x,baseline);stream.showText(safe(text,face));stream.endText();
        }
        void fill(float x,float y,float width,float height,Color color)throws IOException{stream.setNonStrokingColor(color);stream.addRect(x,y,width,height);stream.fill();}
        @Override public void close() throws IOException {stream.close();}
    }
}
