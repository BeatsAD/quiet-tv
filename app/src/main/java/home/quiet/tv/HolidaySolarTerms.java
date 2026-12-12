package home.quiet.tv;

import java.time.LocalDate;

/** Factual Gregorian days from the Hong Kong Observatory's 1901–2100 conversion tables.
 * https://www.hko.gov.hk/en/gts/time/conversion.htm
 */
final class HolidaySolarTerms {
    static LocalDate date(int year,int month){
        if(year<1901||year>2100)return null;
        String dates=month==4?QINGMING:SOLSTICE;
        return LocalDate.of(year,month,(month==4?4:21)+dates.charAt(year-1901)-'0');
    }

    private static final String QINGMING=
        "12211221122111211121112111211121112111211121111111"+
        "11111111111111111111111110111011101110111011101110"+
        "11101110011001100110011001100110011001100010001000"+
        "10001000100010001000100000000000000000000000000001";
    private static final String SOLSTICE=
        "12211221122112211121112111211121112111211121112111"+
        "21111111111111111111111111111111111110111011101110"+
        "11101110111011101110011001100110011001100110011001"+
        "10011000100010001000100010001000100010000000000001";
}
