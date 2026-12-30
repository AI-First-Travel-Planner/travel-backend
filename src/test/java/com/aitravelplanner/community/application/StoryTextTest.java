package com.aitravelplanner.community.application;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/** TASK-187 TC-13 · AC-KP-62.6: lời kể chỉ giữ đậm, nghiêng, danh sách, xuống dòng. */
class StoryTextTest {

    static Stream<Arguments> formats() {
        return Stream.of(
                arguments("Mì **rất đậm vị**, *đi sớm*", "Mì **rất đậm vị**, *đi sớm*"),
                arguments("<b>Đậm</b> và <script>x</script>", "Đậm và x"),
                arguments("# Tiêu đề", "Tiêu đề"),
                arguments("### Tiêu đề nhỏ", "Tiêu đề nhỏ"),
                arguments("> Trích dẫn", "Trích dẫn"),
                arguments("Xem [trang này](https://a.example/b?c=1)", "Xem trang này"),
                arguments("![ảnh quán](https://a.example/x.jpg) đẹp", "ảnh quán đẹp"),
                arguments("Giá `60k` ~~100k~~", "Giá 60k 100k"),
                arguments("2 < 3 và 5 > 4", "2 < 3 và 5 > 4"),
                arguments("#travel #hanoi", "#travel #hanoi"));
    }

    @ParameterizedTest
    @MethodSource("formats")
    void keepsOnlyAllowedFormats(String input, String expected) {
        assertThat(StoryText.clean(input)).isEqualTo(expected);
    }

    @Test
    void keepsListsAndLineBreaks() {
        assertThat(StoryText.clean("Món nên thử:\r\n- Mì Quảng\n- Cao lầu\n\nHết"))
                .isEqualTo("Món nên thử:\n- Mì Quảng\n- Cao lầu\n\nHết");
    }

    @Test
    void dropsCodeFenceMarkers() {
        assertThat(StoryText.clean("```java\nabc\n```\nxong")).isEqualTo("abc\nxong");
    }

    /** Bỏ thẻ một lượt mà ghép lại thành thẻ mới thì vẫn phải bỏ hết. */
    @Test
    void nestedTags_leaveNoTag() {
        assertThat(StoryText.clean("<<b>script>x</<b>script>")).doesNotContain("<script>").doesNotContain("</script>");
    }

    @Test
    void blankOrOnlyMarkup_isNull() {
        assertThat(StoryText.clean(null)).isNull();
        assertThat(StoryText.clean("  \n ")).isNull();
        assertThat(StoryText.clean("<br>")).isNull();
    }

    /** Chuỗi 2.000 ký tự cố tình dài dấu mở không được làm chậm. */
    @Test
    void adversarialInput_isFast() {
        long start = System.nanoTime();
        for (String unit : new String[]{"[", "<", "![", "`", "~~", "](", "<a", "# "}) {
            StoryText.clean(unit.repeat(2000 / unit.length()));
        }
        assertThat(System.nanoTime() - start).isLessThan(2_000_000_000L);
    }
}
