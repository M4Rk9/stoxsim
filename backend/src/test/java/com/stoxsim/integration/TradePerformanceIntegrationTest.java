package com.stoxsim.integration;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import com.stoxsim.account.domain.VirtualAccount;
import com.stoxsim.account.repository.VirtualAccountRepository;
import com.stoxsim.auth.domain.AppUser;
import com.stoxsim.auth.repository.AppUserRepository;
import com.stoxsim.journal.TradePerformanceService;
import com.stoxsim.market.domain.MarketRegion;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.containers.GenericContainer;

@Testcontainers
@SpringBootTest(properties={"stoxsim.market-data.upstox.stream-enabled=false","stoxsim.market-data.upstox.instrument-sync-on-startup=false",
    "stoxsim.market-data.alpaca.instrument-sync-on-startup=false","stoxsim.portfolio.history.enabled=false"})
class TradePerformanceIntegrationTest {
    @Container @ServiceConnection static final PostgreSQLContainer POSTGRES=new PostgreSQLContainer("postgres:17-alpine");
    @Container @ServiceConnection(name="redis") static final GenericContainer<?> REDIS=new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
    @Autowired JdbcTemplate db;
    @Autowired AppUserRepository users;
    @Autowired VirtualAccountRepository accounts;
    @Autowired TradePerformanceService service;
    @Autowired WebApplicationContext context;
    UUID user,account,instrument;MockMvc mvc;
    @BeforeEach void setup() {
        db.execute("TRUNCATE app_user RESTART IDENTITY CASCADE");
        var owner=users.saveAndFlush(new AppUser("performance@test.local","hash","Performance"));user=owner.getId();
        account=accounts.saveAndFlush(new VirtualAccount(owner,MarketRegion.INDIA,new BigDecimal("500000"))).getId();
        instrument=UUID.randomUUID();
        db.update("""
            INSERT INTO instrument(id,provider,instrument_key,market_region,exchange,segment,trading_symbol,name,instrument_type,currency,lot_size,tick_size,last_seen_sync_id,synced_at)
            VALUES (?,'UPSTOX',?,'INDIA','NSE','NSE_EQ','G4TEST','Fixture','EQUITY','INR',1,0.05,?,now())
            """,instrument,"NSE_EQ|"+instrument,UUID.randomUUID());
        mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }
    UUID fill(String side,int quantity,int price,int fees,String at) {
        UUID order=UUID.randomUUID();var instant=Instant.parse(at);
        db.update("""
            INSERT INTO paper_order(id,account_id,instrument_id,idempotency_key,side,order_type,product_type,validity,status,quantity,submitted_for_date,executed_at,execution_price,executed_value)
            VALUES (?,?,?,?,?,'MARKET','DELIVERY','DAY','EXECUTED',?,'2026-12-01',?,?,?)
            """,order,account,instrument,order.toString(),side,quantity,Timestamp.from(instant),price,quantity*price);
        db.update("""
            INSERT INTO trade(order_id,account_id,instrument_id,side,quantity,price,gross_value,charges,executed_at)
            VALUES (?,?,?,?,?,?,?,?,?)
            """,order,account,instrument,side,quantity,price,quantity*price,fees,Timestamp.from(instant));
        return order;
    }
    @Test void acquisitionsBeforeWindowRemainMatchedAndPaginationDoesNotChangeStatistics() throws Exception {
        var order=fill("BUY",10,100,10,"2026-11-01T10:00:00Z");
        UUID note=UUID.randomUUID();
        db.update("INSERT INTO decision_reflection(id,user_id,account_id,order_id,reason,assumptions,risks,expected_outcome,reflection,created_at,updated_at) VALUES (?,?,?,?,'Thesis','','','','',now(),now())",note,user,account,order);
        fill("SELL",4,110,4,"2026-12-01T10:00:00Z");fill("SELL",6,90,6,"2026-12-02T10:00:00Z");
        var first=service.report(user,account,LocalDate.of(2026,12,1),LocalDate.of(2026,12,31),null,0,1);
        var second=service.report(user,account,first.from(),first.to(),null,1,1);
        assertThat(first.realizedNetProfit()).isEqualByComparingTo("-40");assertThat(second.realizedNetProfit()).isEqualByComparingTo("-40");
        assertThat(first.statistics().closedTrades()).isEqualTo(1);assertThat(first.totalExits()).isEqualTo(2);
        assertThat(first.exits()).hasSize(1);assertThat(second.exits().getFirst().netProfit()).isEqualByComparingTo("32");
        assertThat(first.strategies().getFirst().reflectionId()).isEqualTo(note.toString());
        assertThat(first.months().getFirst().realizedNetProfit()).isEqualByComparingTo("-40");
        assertThat(db.queryForObject("SELECT available_cash FROM virtual_account WHERE id=?",BigDecimal.class,account)).isEqualByComparingTo("500000");
        mvc.perform(get(path()).with(jwt().jwt(j->j.subject(user.toString())))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
    }
    String path(){return "/api/v1/accounts/"+account+"/journal/performance?from=2026-12-01&to=2026-12-31";}
    @Test void ownerIsolationRangeBoundsAndMissingHistoryFailClosed() throws Exception {
        mvc.perform(get(path())).andExpect(status().isUnauthorized());
        mvc.perform(get(path()).with(jwt().jwt(j->j.subject(UUID.randomUUID().toString())))).andExpect(status().isNotFound());
        mvc.perform(get(path()+"&page=-1").with(jwt().jwt(j->j.subject(user.toString())))).andExpect(status().isBadRequest());
        fill("SELL",1,100,1,"2026-12-01T10:00:00Z");
        mvc.perform(get(path()).with(jwt().jwt(j->j.subject(user.toString())))).andExpect(status().isConflict());
    }
    @Test void emptyAndSymbolFilteredReportsHaveNoInventedWinRate() {
        var empty=service.report(user,account,LocalDate.of(2026,12,1),LocalDate.of(2026,12,31),null,0,25);
        assertThat(empty.status()).isEqualTo("NO_TRADES");assertThat(empty.statistics().winRatePercent()).isNull();
        fill("BUY",1,100,0,"2026-12-01T10:00:00Z");fill("SELL",1,110,0,"2026-12-02T10:00:00Z");
        var filtered=service.report(user,account,empty.from(),empty.to(),"OTHER",0,25);
        assertThat(filtered.statistics().closedTrades()).isZero();assertThat(filtered.realizedNetProfit()).isZero();
    }
}
