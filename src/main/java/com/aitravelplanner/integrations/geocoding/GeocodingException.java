package com.aitravelplanner.integrations.geocoding;

/**
 * Nhà cung cấp geocoding lỗi hoặc hết giờ. Cố ý <strong>không giữ cause</strong> và chỉ ghi mã HTTP / tên lỗi:
 * khoá truy cập nằm trong query string, thông báo của {@code RestClient} có cả URL ⇒ log ra là lộ khoá.
 */
public class GeocodingException extends RuntimeException {

    public GeocodingException(String message) {
        super(message, null, false, false);
    }
}
