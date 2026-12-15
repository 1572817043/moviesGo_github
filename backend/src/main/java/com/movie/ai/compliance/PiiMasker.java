package com.movie.ai.compliance;

import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * 个人信息脱敏：落库前把手机号、身份证号、邮箱、银行卡号替换为掩码。
 * 依据《生成式人工智能服务管理暂行办法》第 11 条（不得非法留存可识别身份的信息）。
 */
@Component
public class PiiMasker {

    private static final Pattern PHONE = Pattern.compile("(?<!\\d)(1[3-9]\\d)\\d{4}(\\d{4})(?!\\d)");
    private static final Pattern ID_CARD = Pattern.compile("(?<!\\d)(\\d{6})\\d{8}(\\d{3}[0-9Xx])(?!\\d)");
    private static final Pattern EMAIL = Pattern.compile("([A-Za-z0-9._%+-]{1,3})[A-Za-z0-9._%+-]*@([A-Za-z0-9.-]+\\.[A-Za-z]{2,})");
    private static final Pattern BANK_CARD = Pattern.compile("(?<!\\d)(\\d{4})\\d{8,11}(\\d{4})(?!\\d)");

    public String mask(String text) {
        if (text == null || text.isBlank()) {
            return text;
        }
        String s = PHONE.matcher(text).replaceAll("$1****$2");
        s = ID_CARD.matcher(s).replaceAll("$1********$2");
        s = EMAIL.matcher(s).replaceAll("$1***@$2");
        s = BANK_CARD.matcher(s).replaceAll("$1 **** **** $2");
        return s;
    }
}
