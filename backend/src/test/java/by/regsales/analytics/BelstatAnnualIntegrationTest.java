package by.regsales.analytics;
import by.regsales.domain.*;
import by.regsales.repository.*;
import by.regsales.security.AppPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Transactional
class BelstatAnnualIntegrationTest {
 @Autowired MockMvc mvc; @Autowired RoleRepository roles; @Autowired AppUserRepository users; @Autowired RegionRepository regions;
 @Autowired StatisticalIndicatorRepository indicators; @Autowired RegionalStatisticRepository statistics; @Autowired BelstatStatistics belstat;
 @MockitoBean BelstatAnnualClient client;
 private org.springframework.test.web.servlet.request.RequestPostProcessor actor(RoleCode code){
  var role=roles.findByCode(code).orElseGet(()->{var r=new Role();r.setCode(code);r.setName(code.name());return roles.save(r);});
  var u=new AppUser();u.setLogin("annual-"+java.util.UUID.randomUUID());u.setEmail(u.getLogin()+"@example.test");u.setFullName("Annual test");u.setRole(role);users.saveAndFlush(u);
  var p=new AppPrincipal(u);return authentication(UsernamePasswordAuthenticationToken.authenticated(p,null,p.getAuthorities()));
 }
 private void referenceData(){
  for(var code:BelstatWorkbook.regionCodes())if(regions.findAll().stream().noneMatch(r->r.getCode().equals(code))){var r=new Region();r.setCode(code);r.setName(code);regions.saveAndFlush(r);}
  for(var code:java.util.List.of("ANNUAL_AVERAGE_SALARY","ANNUAL_RETAIL_TURNOVER","POPULATION"))if(indicators.findByCode(code).isEmpty()){var i=new StatisticalIndicator();i.setCode(code);i.setName(code);i.setUnit("test");i.setPeriodicity("YEAR");indicators.saveAndFlush(i);}
 }
 @Test void syncPersistsSourcesReadsSavedDataOfflineAndKeepsThemWhenNetworkFails()throws Exception{
  referenceData();var analyst=actor(RoleCode.ANALYST);var files=BelstatAnnualClientTest.files();when(client.download(any())).thenReturn(BelstatAnnualClient.download(BelstatAnnualClientTest.input(),files::get));
  mvc.perform(post("/api/analytics/statistics/annual/sync").with(analyst).with(csrf()).contentType("application/json").content("{\"year\":2025}")).andExpect(status().isOk()).andExpect(jsonPath("$.regions").value(7));
  var snapshot=belstat.latestThrough(LocalDate.of(2025,12,31)).orElseThrow();assertThat(snapshot.regions()).hasSize(7);assertThat(snapshot.regions().getFirst().retailPerCapita()).isEqualByComparingTo("6000");
  assertThat(belstat.sources(2025)).hasSize(3).allMatch(s->s.url()!=null);var count=statistics.count();
  when(client.download(any())).thenThrow(BelstatWebsite.unavailable("Нет соединения с Белстатом"));
  mvc.perform(post("/api/analytics/statistics/annual/sync").with(analyst).with(csrf()).contentType("application/json").content("{}")).andExpect(status().isBadGateway());
  assertThat(statistics.count()).isEqualTo(count);assertThat(belstat.latestThrough(LocalDate.of(2025,12,31)).orElseThrow()).isEqualTo(snapshot);
  mvc.perform(get("/api/analytics/statistics").param("periodStart","2026-01-01").param("periodEnd","2026-01-31").with(analyst)).andExpect(status().isOk()).andExpect(jsonPath("$.source").value("BELSTAT"));
  mvc.perform(post("/api/analytics/statistics/annual/sync").with(actor(RoleCode.MANAGER)).with(csrf()).contentType("application/json").content("{}")).andExpect(status().isForbidden());
 }
}
