package com.ilanguard.aiagent.scenario;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Gövde kalıbı")
class BodyTemplateTest {

    @Test
    @DisplayName("Yineleme kalıbı istenen uzunlukta metne açılır; gövdenin geri kalanı değişmez")
    void expandsRepeatPlaceholders() {
        assertThat(BodyTemplate.expand("{\"title\": \"{repeat:A:5}\", \"brand\": \"{repeat:ş:3}x\"}"))
                .isEqualTo("{\"title\": \"AAAAA\", \"brand\": \"şşşx\"}");
        assertThat(BodyTemplate.expand("{\"title\": \"{repeat:A:120}\"}")).hasSize("{\"title\": \"\"}".length() + 120);
        assertThat(BodyTemplate.expand("{\"title\": \"{repeat:$:2}\"}")).isEqualTo("{\"title\": \"$$\"}");
        assertThat(BodyTemplate.expand("{repeat:A:0}")).isEmpty();
    }

    @Test
    @DisplayName("Kalıp içermeyen, boş ya da null gövde olduğu gibi kalır")
    void leavesOtherBodiesUntouched() {
        assertThat(BodyTemplate.expand("{\"title\": \"Clio\"}")).isEqualTo("{\"title\": \"Clio\"}");
        assertThat(BodyTemplate.expand("")).isEmpty();
        assertThat(BodyTemplate.expand(null)).isNull();
        assertThat(BodyTemplate.problems(null)).isEmpty();
        assertThat(BodyTemplate.problems("{\"title\": \"{repeat:A:120}\"}")).isEmpty();
    }

    @Test
    @DisplayName("Hatalı kalıp ve aşırı büyük yineleme sayısı sorun olarak bildirilir")
    void reportsInvalidPlaceholders() {
        assertThat(BodyTemplate.problems("{repeat:AB:5}")).singleElement().asString()
                .startsWith("geçersiz yineleme kalıbı {repeat:AB:5}");
        assertThat(BodyTemplate.problems("{repeat:A}")).singleElement().asString().startsWith("geçersiz yineleme kalıbı");
        assertThat(BodyTemplate.problems("{repeat:A:200001}"))
                .containsExactly("yineleme sayısı en çok 200000 olabilir: {repeat:A:200001}");
        assertThat(BodyTemplate.problems("{repeat:A:200000}")).isEmpty();
    }
}
