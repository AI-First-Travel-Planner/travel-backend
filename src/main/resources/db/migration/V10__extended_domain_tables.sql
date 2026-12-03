-- V10 · Các bảng mở rộng cho module riêng (account mở rộng, analytics, chat, costing thực chi, place, check_in, recommendation_log, social, trip mở rộng).
-- Không đụng tới bất kỳ bảng nào đã có của main V1..V9 (account, consent, idempotency_key, travel_profile, destination, trip, trip_destination, plan_job, plan_option, itinerary, itinerary_day, itinerary_activity, itinerary_leg, revoked_token, deletion_log).
-- Khai báo đầy đủ FOREIGN KEY (REFERENCES) đồng nhất với các cột *_id trong Entity Java (giống quy ước V2..V9 trên main).
-- Riêng 3 cột đa hình (notification.ref_id, activity_log.resource_id, vote.resource_id) không gắn FK cố định.

CREATE TABLE public.device_token (
    id uuid NOT NULL PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    platform character varying(32) NOT NULL,
    fcm_token character varying(512) NOT NULL,
    created_at timestamp without time zone NOT NULL,
    updated_at timestamp without time zone NOT NULL
);

CREATE TABLE public.file_asset (
    id uuid NOT NULL PRIMARY KEY,
    owner_account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    purpose character varying(50),
    content_type character varying(100) NOT NULL,
    object_key character varying(512) NOT NULL,
    url character varying(1024) NOT NULL,
    size_bytes bigint NOT NULL,
    created_at timestamp without time zone NOT NULL,
    CONSTRAINT file_asset_size_bytes_check CHECK (size_bytes >= 0)
);

CREATE TABLE public.notification (
    id uuid NOT NULL PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    type character varying(50) NOT NULL,
    title character varying(255) NOT NULL,
    content text,
    ref_type character varying(50),
    ref_id uuid,
    is_read boolean NOT NULL,
    created_at timestamp without time zone NOT NULL
);

CREATE TABLE public.refresh_token (
    id uuid NOT NULL PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    token_hash character varying(512) NOT NULL,
    device_info character varying(500),
    revoked boolean NOT NULL,
    expires_at timestamp without time zone NOT NULL,
    created_at timestamp without time zone NOT NULL
);

CREATE TABLE public.user_follow (
    id uuid NOT NULL PRIMARY KEY,
    follower_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    following_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    created_at timestamp without time zone NOT NULL
);

CREATE TABLE public.verification_token (
    id uuid NOT NULL PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    type character varying(32) NOT NULL,
    token_hash character varying(512) NOT NULL,
    expires_at timestamp without time zone NOT NULL,
    used_at timestamp without time zone,
    created_at timestamp without time zone NOT NULL
);

CREATE TABLE public.activity_log (
    id uuid NOT NULL PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    action character varying(100) NOT NULL,
    resource_type character varying(100),
    resource_id uuid,
    details jsonb,
    created_at timestamp without time zone NOT NULL
);

CREATE TABLE public.chat_conversation (
    id uuid NOT NULL PRIMARY KEY,
    trip_id uuid NOT NULL REFERENCES public.trip (id) ON DELETE CASCADE,
    initiated_by_account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    latest_message text,
    latest_message_at timestamp without time zone,
    created_at timestamp without time zone NOT NULL
);

CREATE TABLE public.chat_message (
    id uuid NOT NULL PRIMARY KEY,
    conversation_id uuid NOT NULL REFERENCES public.chat_conversation (id) ON DELETE CASCADE,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    message_type character varying(32) NOT NULL,
    content text NOT NULL,
    created_at timestamp without time zone NOT NULL
);

CREATE TABLE public.chat_proposal (
    id uuid NOT NULL PRIMARY KEY,
    conversation_id uuid NOT NULL REFERENCES public.chat_conversation (id) ON DELETE CASCADE,
    proposal_type character varying(50) NOT NULL,
    status character varying(32) NOT NULL,
    proposal_data jsonb NOT NULL,
    created_at timestamp without time zone NOT NULL
);

CREATE TABLE public.category_budget (
    id uuid NOT NULL PRIMARY KEY,
    trip_id uuid NOT NULL REFERENCES public.trip (id) ON DELETE CASCADE,
    category character varying(50) NOT NULL,
    budget_amount bigint NOT NULL,
    created_at timestamp without time zone NOT NULL,
    updated_at timestamp without time zone NOT NULL,
    CONSTRAINT category_budget_budget_amount_check CHECK (budget_amount >= 0)
);

CREATE UNIQUE INDEX idx_category_budget_unique ON public.category_budget USING btree (trip_id, category);

CREATE TABLE public.expense (
    id uuid NOT NULL PRIMARY KEY,
    trip_id uuid NOT NULL REFERENCES public.trip (id) ON DELETE CASCADE,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    paid_by_account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    category character varying(50) NOT NULL,
    amount bigint NOT NULL,
    trip_date date,
    receipt_url character varying(1024),
    description text,
    created_at timestamp without time zone NOT NULL,
    updated_at timestamp without time zone NOT NULL,
    CONSTRAINT expense_amount_check CHECK (amount >= 0)
);

CREATE TABLE public.group_expense (
    id uuid NOT NULL PRIMARY KEY,
    trip_id uuid NOT NULL REFERENCES public.trip (id) ON DELETE CASCADE,
    paid_by_account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    amount bigint NOT NULL,
    description text,
    created_at timestamp without time zone NOT NULL,
    CONSTRAINT group_expense_amount_check CHECK (amount >= 0)
);

CREATE TABLE public.expense_split (
    id uuid NOT NULL PRIMARY KEY,
    group_expense_id uuid NOT NULL REFERENCES public.group_expense (id) ON DELETE CASCADE,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    amount bigint NOT NULL,
    is_settled boolean NOT NULL,
    settled_at timestamp without time zone,
    CONSTRAINT expense_split_amount_check CHECK (amount >= 0)
);

CREATE TABLE public.place (
    id uuid NOT NULL PRIMARY KEY,
    destination_id uuid NOT NULL REFERENCES public.destination (id) ON DELETE CASCADE,
    google_place_id character varying(255),
    name character varying(255) NOT NULL,
    type character varying(50) NOT NULL,
    category character varying(50),
    address text,
    latitude numeric(38,6) NOT NULL,
    longitude numeric(38,6) NOT NULL,
    rating numeric(38,2),
    avg_visit_minutes integer,
    visit_duration_status character varying(16) NOT NULL DEFAULT 'UNKNOWN',
    visit_duration_source_type character varying(32),
    visit_duration_source_url character varying(1024),
    visit_duration_verified_at timestamp without time zone,
    visit_duration_verified_by character varying(100),
    estimated_cost bigint,
    price_unit character varying(20),
    price_source character varying(100),
    price_updated_at timestamp without time zone,
    provider_url character varying(1024),
    opening_hours jsonb,
    status character varying(32) NOT NULL,
    data_source character varying(32),
    source_ref character varying(255),
    notability integer,
    suggested_by uuid REFERENCES public.account (id) ON DELETE SET NULL,
    created_at timestamp without time zone NOT NULL,
    updated_at timestamp without time zone NOT NULL,
    CONSTRAINT place_avg_visit_minutes_check CHECK (avg_visit_minutes >= 0),
    CONSTRAINT place_estimated_cost_check CHECK (estimated_cost >= 0),
    CONSTRAINT place_notability_check CHECK (notability >= 0),
    CONSTRAINT place_visit_duration_status_check
        CHECK (visit_duration_status IN ('UNKNOWN', 'UNVERIFIED', 'VERIFIED', 'TEST_SEED')),
    CONSTRAINT place_visit_duration_verified_check
        CHECK (visit_duration_status <> 'VERIFIED'
               OR (avg_visit_minutes > 0
                   AND visit_duration_source_type IS NOT NULL
                   AND visit_duration_verified_at IS NOT NULL
                   AND visit_duration_verified_by IS NOT NULL)),
    CONSTRAINT place_price_unit_check
        CHECK (price_unit IN ('per_person', 'per_group', 'per_vehicle', 'per_room_night'))
);

CREATE UNIQUE INDEX ux_place_destination_source_ref ON public.place (destination_id, data_source, source_ref)
    WHERE source_ref IS NOT NULL;

CREATE TABLE public.place_image (
    id uuid NOT NULL PRIMARY KEY,
    place_id uuid NOT NULL REFERENCES public.place (id) ON DELETE CASCADE,
    image_url character varying(1024) NOT NULL,
    source character varying(100),
    source_url character varying(1024),
    author character varying(500),
    license character varying(100),
    license_url character varying(500),
    created_at timestamp without time zone NOT NULL
);

CREATE INDEX ix_place_image_place_id ON public.place_image (place_id);

CREATE TABLE public.check_in (
    id uuid NOT NULL PRIMARY KEY,
    activity_id uuid NOT NULL REFERENCES public.itinerary_activity (id) ON DELETE CASCADE,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    media_count integer,
    checked_in_at timestamp without time zone NOT NULL,
    created_at timestamp without time zone NOT NULL,
    CONSTRAINT check_in_media_count_check CHECK (media_count >= 0)
);

CREATE TABLE public.recommendation_log (
    id uuid NOT NULL PRIMARY KEY,
    account_id uuid REFERENCES public.account (id) ON DELETE CASCADE,
    trip_id uuid REFERENCES public.trip (id) ON DELETE SET NULL,
    recommendation_type character varying(50),
    recommendation_source character varying(100),
    request jsonb,
    response jsonb,
    recommendations jsonb,
    score double precision,
    model_name character varying(100),
    latency_ms bigint,
    created_at timestamp without time zone NOT NULL,
    CONSTRAINT recommendation_log_latency_ms_check CHECK (latency_ms >= 0)
);

CREATE INDEX recommendation_log_account_created_idx
    ON public.recommendation_log (account_id, created_at DESC);

CREATE TABLE public.community_post (
    id uuid NOT NULL PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    itinerary_id uuid REFERENCES public.itinerary (id) ON DELETE SET NULL,
    title character varying(500) NOT NULL,
    content text NOT NULL,
    media_urls jsonb,
    is_public boolean NOT NULL,
    created_at timestamp without time zone NOT NULL,
    updated_at timestamp without time zone NOT NULL
);

CREATE INDEX community_post_itinerary_public_idx
    ON public.community_post (itinerary_id)
    WHERE is_public = true AND itinerary_id IS NOT NULL;

CREATE TABLE public.post_comment (
    id uuid NOT NULL PRIMARY KEY,
    post_id uuid NOT NULL REFERENCES public.community_post (id) ON DELETE CASCADE,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    parent_comment_id uuid REFERENCES public.post_comment (id) ON DELETE CASCADE,
    content text NOT NULL,
    created_at timestamp without time zone NOT NULL,
    updated_at timestamp without time zone NOT NULL
);

CREATE TABLE public.post_like (
    id uuid NOT NULL PRIMARY KEY,
    post_id uuid NOT NULL REFERENCES public.community_post (id) ON DELETE CASCADE,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    created_at timestamp without time zone NOT NULL
);

CREATE UNIQUE INDEX idx_post_like_unique ON public.post_like USING btree (post_id, account_id);

CREATE TABLE public.report (
    id uuid NOT NULL PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    reported_account_id uuid REFERENCES public.account (id) ON DELETE SET NULL,
    report_type character varying(50) NOT NULL,
    status character varying(32) NOT NULL,
    content text,
    resolved_at timestamp without time zone,
    created_at timestamp without time zone NOT NULL
);

CREATE TABLE public.review (
    id uuid NOT NULL PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    place_id uuid NOT NULL REFERENCES public.place (id) ON DELETE CASCADE,
    rating numeric(38,2) NOT NULL,
    content text,
    created_at timestamp without time zone NOT NULL,
    updated_at timestamp without time zone NOT NULL
);

CREATE TABLE public.saved_itinerary (
    id uuid NOT NULL PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    itinerary_id uuid NOT NULL REFERENCES public.itinerary (id) ON DELETE CASCADE,
    saved_at timestamp without time zone NOT NULL
);

CREATE UNIQUE INDEX idx_saved_itinerary_unique ON public.saved_itinerary USING btree (account_id, itinerary_id);

CREATE TABLE public.vote (
    id uuid NOT NULL PRIMARY KEY,
    resource_id uuid NOT NULL,
    resource_type character varying(50) NOT NULL,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    vote_type character varying(32) NOT NULL,
    created_at timestamp without time zone NOT NULL
);

CREATE TABLE public.invitation (
    id uuid NOT NULL PRIMARY KEY,
    trip_id uuid NOT NULL REFERENCES public.trip (id) ON DELETE CASCADE,
    inviter_account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    invitee_account_id uuid REFERENCES public.account (id) ON DELETE SET NULL,
    invitee_email character varying(254) NOT NULL,
    token_hash character varying(512) NOT NULL,
    status character varying(32) NOT NULL,
    expires_at timestamp without time zone NOT NULL,
    created_at timestamp without time zone NOT NULL
);

CREATE TABLE public.trip_member (
    id uuid NOT NULL PRIMARY KEY,
    trip_id uuid NOT NULL REFERENCES public.trip (id) ON DELETE CASCADE,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    role character varying(32) NOT NULL,
    joined_at timestamp without time zone NOT NULL
);

CREATE UNIQUE INDEX idx_trip_member_unique ON public.trip_member USING btree (trip_id, account_id);

CREATE TABLE public.trip_preference (
    id uuid NOT NULL PRIMARY KEY,
    trip_id uuid NOT NULL UNIQUE REFERENCES public.trip (id) ON DELETE CASCADE,
    num_people integer,
    departure_time character varying(10),
    return_time character varying(10),
    departure_time_type character varying(32),
    return_time_type character varying(32),
    expected_arrival_time character varying(10),
    origin_mode character varying(32),
    origin_name character varying(255),
    end_location_mode character varying(32),
    end_location_name character varying(255),
    accommodation_mode character varying(32),
    room_count integer,
    room_price_per_night bigint,
    intercity_transport_cost bigint,
    local_transport_cost bigint,
    travel_style character varying(100),
    preferred_transportation character varying(255),
    special_request text,
    interests jsonb,
    created_at timestamp without time zone NOT NULL,
    updated_at timestamp without time zone NOT NULL,
    CONSTRAINT trip_preference_num_people_check CHECK (num_people >= 1),
    CONSTRAINT trip_preference_departure_type_check
        CHECK (departure_time_type IN ('ready_at_destination', 'leave_origin')),
    CONSTRAINT trip_preference_return_type_check
        CHECK (return_time_type IN ('depart_last_place', 'arrive_end_point')),
    CONSTRAINT trip_preference_origin_mode_check
        CHECK (origin_mode IN ('at_destination', 'manual')),
    CONSTRAINT trip_preference_end_location_check
        CHECK (end_location_mode IN ('same_as_origin', 'other')),
    CONSTRAINT trip_preference_accommodation_check
        CHECK (accommodation_mode IN ('no_overnight', 'free_stay', 'booked', 'need_recommendation')),
    CONSTRAINT trip_preference_room_count_check CHECK (room_count >= 0),
    CONSTRAINT trip_preference_room_price_check CHECK (room_price_per_night >= 0),
    CONSTRAINT trip_preference_intercity_cost_check CHECK (intercity_transport_cost >= 0),
    CONSTRAINT trip_preference_local_cost_check CHECK (local_transport_cost >= 0)
);
