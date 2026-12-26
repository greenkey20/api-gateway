package com.tradegene.api_gateway.utils;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** 빈 값 검사: starter CommonUtil과 같은 기준. */
class CommonUtilTest {

    @ParameterizedTest(name = "\"{0}\"")
    @DisplayName("null, 빈 문자열, 공백뿐인 문자열은 빈 값임")
    @NullSource
    @ValueSource(strings = {"", "   ", "\t\n"})
    void 빈_값(String value) {
        assertThat(CommonUtil.isNullOrBlank(value)).isTrue();
    }

    @ParameterizedTest(name = "\"{0}\"")
    @DisplayName("글자가 하나라도 있으면 빈 값이 아님")
    @ValueSource(strings = {"a", " a ", "0"})
    void 글자가_있음(String value) {
        assertThat(CommonUtil.isNullOrBlank(value)).isFalse();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("null과 0은 비어 있는 ID임")
    @NullSource
    @ValueSource(longs = 0)
    void 비어_있는_ID(Long value) {
        assertThat(CommonUtil.isNullOrZero(value)).isTrue();
    }

    @Test
    @DisplayName("0이 아닌 ID는 비어 있지 않음")
    void ID가_있음() {
        assertThat(CommonUtil.isNullOrZero(42L)).isFalse();
    }
}
