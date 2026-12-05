package by.regsales.analytics;
import by.regsales.common.ApiException;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.junit.jupiter.api.Test;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
class BelstatAnnualClientTest {
 static final URI SALARY=URI.create("https://www.belstat.gov.by/upload/annual-salary.xlsx"), TURNOVER=URI.create("https://www.belstat.gov.by/upload/annual-turnover.xlsx"), POPULATION=URI.create("https://www.belstat.gov.by/upload/population.xlsx");
 static BelstatAnnualClient.Input input(){return new BelstatAnnualClient.Input(2025,SALARY.toString(),TURNOVER.toString(),POPULATION.toString());}
 static Map<URI,byte[]> files() throws Exception{return Map.of(SALARY,book("Средняя зарплата, рублей",2000,false),TURNOVER,book("Розничный товарооборот, млн. рублей",6000,false),POPULATION,book("Численность населения на 1 января, тыс. человек",1000,false));}
 static byte[] book(String title,double value,boolean xls)throws Exception{
  try(Workbook wb=xls?new HSSFWorkbook():new XSSFWorkbook();var out=new ByteArrayOutputStream()){
   var sheet=wb.createSheet();var header=sheet.createRow(0);header.createCell(0).setCellValue(title);header.createCell(1).setCellValue(2024);header.createCell(2).setCellValue(2025);
   int n=1;for(var code:new TreeSet<>(BelstatWorkbook.regionCodes())){var row=sheet.createRow(n++);row.createCell(0).setCellValue(code);row.createCell(1).setCellValue(value-1);row.createCell(2).setCellValue(value);}
   wb.write(out);return out.toByteArray();
  }
 }
 @Test void downloadsCompletedYearNormalizesUnitsAndPreservesSources()throws Exception{
  var files=files();var d=BelstatAnnualClient.download(input(),files::get);assertThat(d.year()).isEqualTo(2025);
  assertThat(d.population().years().get(2025).get("BY-HM")).isEqualByComparingTo("1000000");
  assertThat(d.turnover().years().get(2025).get("BY-HM")).isEqualByComparingTo("6000000000");assertThat(d.salary().url()).isEqualTo(SALARY);
 }
 @Test void discoversOfficialBooksAndReadsXls()throws Exception{
  var files=new HashMap<>(files());files.put(BelstatAnnualClient.SALARY,html(SALARY,"Заработная плата по областям"));files.put(BelstatAnnualClient.TURNOVER,html(TURNOVER,"Розничный товарооборот по областям"));files.put(BelstatAnnualClient.POPULATION,html(POPULATION,"Численность населения"));
  assertThat(BelstatAnnualClient.download(new BelstatAnnualClient.Input(null,null,null,null),files::get).year()).isEqualTo(2025);
  assertThat(BelstatWorkbook.readOfficial(book("Население, тыс. человек",1000.5,true),"Численность населения").get(2025).get("BY-VI")).isEqualByComparingTo("1000500");
 }
 @Test void rejectsExternalUrlsMissingUnitsAndIncomparableYears()throws Exception{
  assertThatThrownBy(()->BelstatAnnualClient.download(new BelstatAnnualClient.Input(2025,"https://example.com/a.xlsx",null,null),url->{throw new AssertionError("External request");})).isInstanceOf(ApiException.class).hasMessageContaining("официального сайта");
  assertThatThrownBy(()->BelstatWorkbook.readOfficial(book("Показатели",1000,false),"Численность населения")).isInstanceOf(ApiException.class).hasMessageContaining("единицы");
  var files=files();assertThatThrownBy(()->BelstatAnnualClient.download(new BelstatAnnualClient.Input(2023,SALARY.toString(),TURNOVER.toString(),POPULATION.toString()),files::get)).isInstanceOf(ApiException.class).hasMessageContaining("общего завершённого года");
 }
 @Test void offlineFailsWithoutInventedData(){assertThatThrownBy(()->BelstatAnnualClient.download(input(),url->{throw BelstatWebsite.unavailable("Нет соединения");})).isInstanceOf(ApiException.class).hasMessageContaining("Нет соединения");}
 @Test void readsAnnualHtmlTableWithFootnotesAndExplicitUnit(){
  var html=new StringBuilder("<title>Население</title><p>тыс. человек</p><table><tr><th>Регион</th><th>2025</th></tr>");
  for(var code:new TreeSet<>(BelstatWorkbook.regionCodes()))html.append("<tr><td>").append(code).append("<sup>1</sup></td><td>1 000,5</td></tr>");
  html.append("</table>");
  assertThat(BelstatWorkbook.readOfficialHtml(html.toString(),"Численность населения").get(2025).get("BY-HM")).isEqualByComparingTo("1000500");
 }
 static byte[] html(URI uri,String label){return ("<a href='"+uri+"'>"+label+"</a>").getBytes(StandardCharsets.UTF_8);}
}
