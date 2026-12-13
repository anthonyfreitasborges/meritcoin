package br.com.meritcoin;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class BenefitPoliciesTest {
    final BenefitPolicies policies=new BenefitPolicies(List.of(new StandardBenefit(),new PercentageBenefit(),new FixedBenefit(),new ProgressiveBenefit(),new SpecialBenefit()));
    Advantage advantage(int cost,BenefitConfig config) { var a=new Advantage(); a.custoMoedas=cost; a.politica=config; return a; }
    @Test void legacyAndPercentageRounding() {
        assertEquals(101,policies.calculate(advantage(101,null),0).custoFinal());
        assertEquals(91,policies.calculate(advantage(101,new BenefitConfig("PERCENTUAL",10,null,null,null)),0).custoFinal());
        assertEquals(0,policies.calculate(advantage(101,new BenefitConfig("PERCENTUAL",100,null,null,null)),0).custoFinal());
        assertEquals(1932735283,policies.calculate(advantage(Integer.MAX_VALUE,new BenefitConfig("PERCENTUAL",10,null,null,null)),0).custoFinal());
    }
    @Test void fixedDiscountAndInvalidConfigs() {
        assertEquals(70,policies.calculate(advantage(100,new BenefitConfig("FIXO",null,30,null,null)),0).custoFinal());
        for(int discount:new int[]{-1,0,101}) assertThrows(IllegalArgumentException.class,()->policies.normalize(new BenefitConfig("FIXO",null,discount,null,null),100));
        for(int percent:new int[]{0,-1,101}) assertThrows(IllegalArgumentException.class,()->policies.normalize(new BenefitConfig("PERCENTUAL",percent,null,null,null),100));
        assertThrows(IllegalArgumentException.class,()->policies.normalize(new BenefitConfig("INVALID",null,null,null,null),100));
    }
    @Test void progressiveBoundariesAndValidation() {
        var config=new BenefitConfig("PROGRESSIVO",null,null,null,List.of(new BenefitTier(100L,10),new BenefitTier(500L,25)));
        var a=advantage(100,config);
        assertEquals(100,policies.calculate(a,99).custoFinal());
        assertEquals(90,policies.calculate(a,100).custoFinal());
        assertEquals(90,policies.calculate(a,499).custoFinal());
        assertEquals(75,policies.calculate(a,500).custoFinal());
        assertEquals(75,policies.calculate(a,1000).custoFinal());
        assertThrows(IllegalArgumentException.class,()->policies.normalize(new BenefitConfig("PROGRESSIVO",null,null,null,List.of()),100));
        assertThrows(IllegalArgumentException.class,()->policies.normalize(new BenefitConfig("PROGRESSIVO",null,null,null,List.of(new BenefitTier(100L,20),new BenefitTier(100L,30))),100));
        assertThrows(IllegalArgumentException.class,()->policies.normalize(new BenefitConfig("PROGRESSIVO",null,null,null,List.of(new BenefitTier(100L,20),new BenefitTier(200L,10))),100));
    }
    @Test void specialEligibilityAndPersistence() {
        var config=new BenefitConfig("ESPECIAL",50,null,200L,null);
        assertFalse(policies.calculate(advantage(100,config),199).elegivel());
        assertTrue(policies.calculate(advantage(100,config),200).elegivel());
        assertEquals(50,policies.calculate(advantage(100,config),200).custoFinal());
        var converter=new BenefitConfigConverter();
        assertEquals(config,converter.convertToEntityAttribute(converter.convertToDatabaseColumn(config)));
        assertEquals("PADRAO",converter.convertToEntityAttribute(null).tipo());
    }
}
