package com.aitravelplanner.integrations.placedata;

/** Nguồn dữ liệu địa điểm lỗi, hết giờ, hoặc trả kết quả hỏng. Thông báo cố định, không kèm toạ độ hay URL. */
public class PlaceDataException extends RuntimeException {

    public PlaceDataException(String message) {
        super(message);
    }
}
