package com.aitravelplanner.integrations.images;

/**
 * Một ảnh kèm thông tin ghi nguồn (ảnh Commons theo CC BY / CC BY-SA… bắt buộc hiện tác giả + giấy phép + nguồn).
 *
 * @param url        ảnh thu nhỏ để hiển thị
 * @param sourceUrl  trang mô tả ảnh (Commons)
 * @param author     tác giả, chữ thuần; {@code null} nếu nguồn không ghi
 * @param license    tên ngắn của giấy phép (vd {@code CC BY-SA 4.0})
 * @param licenseUrl liên kết giấy phép; {@code null} nếu không có (vd public domain)
 */
public record ImageInfo(String url, String sourceUrl, String author, String license, String licenseUrl) {
}
