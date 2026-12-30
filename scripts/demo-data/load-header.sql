-- Tệp do generate.py sinh ra, đừng sửa tay. Nạp bộ dữ liệu mẫu cho bản demo.
-- Người, chuyến đi, lời kể, đánh giá đều hư cấu. Mọi id bắt đầu bằng 0190da7a-.
-- Chạy thử: psql ... -v ghi=0 -f load.sql     Ghi thật: -v ghi=1
\set ON_ERROR_STOP on
\encoding UTF8
\if :{?ghi}
\else
\set ghi 0
\endif
SET client_min_messages = warning;
BEGIN;
SET LOCAL lock_timeout = '10s';
SET LOCAL statement_timeout = '120s';
CREATE TEMP TABLE mau_truoc ON COMMIT DROP AS
SELECT (SELECT count(*) FROM account WHERE id::text NOT LIKE '0190da7a-%') AS nguoi_that;
CREATE TEMP TABLE mau_can (source_ref text PRIMARY KEY) ON COMMIT DROP;
CREATE TEMP TABLE mau_intercity (id uuid, day_id uuid, from_destination_id uuid, to_destination_id uuid,
    transport_mode text) ON COMMIT DROP;
CREATE TEMP TABLE mau_check_in (id uuid, n int, owner_id uuid, place_id uuid, story text, visibility text,
    visited_on date, created_at timestamptz) ON COMMIT DROP;
