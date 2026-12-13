package br.com.meritcoin;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.springframework.stereotype.Component;
import java.util.*;

record BenefitTier(Long minimoMoedas, Integer percentual) {}
record BenefitConfig(String tipo, Integer percentual, Integer descontoMoedas, Long minimoMoedas, List<BenefitTier> faixas) {
    static BenefitConfig standard() { return new BenefitConfig("PADRAO", null, null, null, List.of()); }
}
record BenefitQuote(int custoOriginal, int custoFinal, int descontoMoedas, boolean elegivel, String regra, long moedasRecebidas) {}

@Converter
class BenefitConfigConverter implements AttributeConverter<BenefitConfig, String> {
    private static final ObjectMapper JSON = new ObjectMapper();
    public String convertToDatabaseColumn(BenefitConfig value) {
        if(value == null) return null;
        try { return JSON.writeValueAsString(value); }
        catch(Exception e) { throw new IllegalStateException("Não foi possível salvar a política.", e); }
    }
    public BenefitConfig convertToEntityAttribute(String value) {
        if(value == null) return BenefitConfig.standard();
        try { return JSON.readValue(value, BenefitConfig.class); }
        catch(Exception e) { throw new IllegalStateException("Não foi possível ler a política.", e); }
    }
}

/** Each strategy owns validation and calculation; Spring discovers new implementations. */
interface BenefitPolicy {
    String type();
    void validate(BenefitConfig config, int cost);
    BenefitQuote calculate(BenefitConfig config, int cost, long received);
    static void percentage(Integer value) {
        if(value == null || value < 1 || value > 100) throw new IllegalArgumentException("Percentual deve estar entre 1 e 100.");
    }
    static BenefitQuote quote(int cost, int discount, boolean eligible, String rule, long received) {
        return new BenefitQuote(cost, cost-discount, discount, eligible, rule, received);
    }
    static int discount(int cost, int percent) { return (int)((long)cost * percent / 100); }
}

@Component
class BenefitPolicies {
    private final Map<String, BenefitPolicy> strategies = new HashMap<>();
    BenefitPolicies(List<BenefitPolicy> policies) {
        for(var policy : policies) if(strategies.putIfAbsent(policy.type(), policy) != null)
            throw new IllegalStateException("Política duplicada: " + policy.type());
    }
    BenefitConfig normalize(BenefitConfig config, int cost) {
        var normalized = config == null ? BenefitConfig.standard() : config;
        strategy(normalized).validate(normalized, cost);
        return normalized;
    }
    BenefitQuote calculate(Advantage advantage, long received) {
        var config = normalize(advantage.politica, advantage.custoMoedas);
        return strategy(config).calculate(config, advantage.custoMoedas, received);
    }
    private BenefitPolicy strategy(BenefitConfig config) {
        var policy = strategies.get(config.tipo());
        if(policy == null) throw new IllegalArgumentException("Política de benefício desconhecida.");
        return policy;
    }
}

@Component
class StandardBenefit implements BenefitPolicy {
    public String type() { return "PADRAO"; }
    public void validate(BenefitConfig c, int cost) {}
    public BenefitQuote calculate(BenefitConfig c, int cost, long received) {
        return BenefitPolicy.quote(cost, 0, true, "Custo padrão, sem desconto.", received);
    }
}
@Component
class PercentageBenefit implements BenefitPolicy {
    public String type() { return "PERCENTUAL"; }
    public void validate(BenefitConfig c, int cost) { BenefitPolicy.percentage(c.percentual()); }
    public BenefitQuote calculate(BenefitConfig c, int cost, long received) {
        return BenefitPolicy.quote(cost, BenefitPolicy.discount(cost,c.percentual()), true, c.percentual()+"% de desconto sobre o custo em MC.", received);
    }
}
@Component
class FixedBenefit implements BenefitPolicy {
    public String type() { return "FIXO"; }
    public void validate(BenefitConfig c, int cost) {
        if(c.descontoMoedas()==null || c.descontoMoedas()<1 || c.descontoMoedas()>cost)
            throw new IllegalArgumentException("Desconto fixo deve ser positivo e não superar o custo original.");
    }
    public BenefitQuote calculate(BenefitConfig c, int cost, long received) {
        return BenefitPolicy.quote(cost, c.descontoMoedas(), true, c.descontoMoedas()+" MC de desconto.", received);
    }
}
@Component
class ProgressiveBenefit implements BenefitPolicy {
    public String type() { return "PROGRESSIVO"; }
    public void validate(BenefitConfig c, int cost) {
        if(c.faixas()==null || c.faixas().isEmpty() || c.faixas().size()>20) throw new IllegalArgumentException("Informe de 1 a 20 faixas progressivas.");
        long last=-1; int percent=0;
        for(var tier:c.faixas()) {
            if(tier==null || tier.minimoMoedas()==null || tier.minimoMoedas()<0 || tier.minimoMoedas()<=last)
                throw new IllegalArgumentException("As faixas devem ter limites distintos, crescentes e não negativos.");
            BenefitPolicy.percentage(tier.percentual());
            if(tier.percentual()<=percent) throw new IllegalArgumentException("Os descontos devem aumentar a cada faixa.");
            last=tier.minimoMoedas(); percent=tier.percentual();
        }
    }
    public BenefitQuote calculate(BenefitConfig c, int cost, long received) {
        int percent=c.faixas().stream().filter(t->received>=t.minimoMoedas()).mapToInt(BenefitTier::percentual).max().orElse(0);
        return BenefitPolicy.quote(cost, BenefitPolicy.discount(cost,percent), true, "Desconto atual: "+percent+"%, conforme o total histórico de MC recebidas.", received);
    }
}
@Component
class SpecialBenefit implements BenefitPolicy {
    public String type() { return "ESPECIAL"; }
    public void validate(BenefitConfig c, int cost) {
        BenefitPolicy.percentage(c.percentual());
        if(c.minimoMoedas()==null || c.minimoMoedas()<1) throw new IllegalArgumentException("Informe um mínimo positivo de moedas recebidas.");
    }
    public BenefitQuote calculate(BenefitConfig c, int cost, long received) {
        boolean eligible=received>=c.minimoMoedas();
        return BenefitPolicy.quote(cost, BenefitPolicy.discount(cost,c.percentual()), eligible,
            c.percentual()+"% de desconto exclusivo a partir de "+c.minimoMoedas()+" MC recebidas no histórico."+(eligible?"":" Faltam "+(c.minimoMoedas()-received)+" MC recebidas."), received);
    }
}
