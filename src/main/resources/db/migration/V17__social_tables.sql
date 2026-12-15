-- V17 · Independent Social module tables (Zero-Touch: no ALTER TABLE on V1..V16 core tables).
-- Tables: social_profile, social_follow, community_post, post_comment, post_like, review, saved_itinerary, report, vote.

CREATE TABLE IF NOT EXISTS public.social_profile (
    account_id uuid NOT NULL PRIMARY KEY REFERENCES public.account (id) ON DELETE CASCADE,
    display_name character varying(120) NOT NULL,
    avatar_url character varying(1024),
    bio character varying(500),
    created_at timestamp without time zone NOT NULL DEFAULT now(),
    updated_at timestamp without time zone NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.social_follow (
    id uuid NOT NULL PRIMARY KEY,
    follower_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    following_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    created_at timestamp without time zone NOT NULL DEFAULT now(),
    CONSTRAINT social_follow_no_self CHECK (follower_id <> following_id)
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_social_follow_unique
    ON public.social_follow USING btree (follower_id, following_id);

CREATE INDEX IF NOT EXISTS idx_social_follow_following
    ON public.social_follow USING btree (following_id);

CREATE TABLE IF NOT EXISTS public.community_post (
    id uuid NOT NULL PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    itinerary_id uuid REFERENCES public.itinerary (id) ON DELETE SET NULL,
    title character varying(500) NOT NULL,
    content text NOT NULL,
    media_urls jsonb,
    is_public boolean NOT NULL DEFAULT true,
    created_at timestamp without time zone NOT NULL DEFAULT now(),
    updated_at timestamp without time zone NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_community_post_public_created
    ON public.community_post (is_public, created_at DESC);

CREATE INDEX IF NOT EXISTS community_post_itinerary_public_idx
    ON public.community_post (itinerary_id)
    WHERE is_public = true AND itinerary_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS public.post_comment (
    id uuid NOT NULL PRIMARY KEY,
    post_id uuid NOT NULL REFERENCES public.community_post (id) ON DELETE CASCADE,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    parent_comment_id uuid REFERENCES public.post_comment (id) ON DELETE CASCADE,
    content text NOT NULL,
    created_at timestamp without time zone NOT NULL DEFAULT now(),
    updated_at timestamp without time zone NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_post_comment_post_created
    ON public.post_comment (post_id, created_at DESC);

CREATE TABLE IF NOT EXISTS public.post_like (
    id uuid NOT NULL PRIMARY KEY,
    post_id uuid NOT NULL REFERENCES public.community_post (id) ON DELETE CASCADE,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    created_at timestamp without time zone NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_post_like_unique
    ON public.post_like USING btree (post_id, account_id);

CREATE TABLE IF NOT EXISTS public.review (
    id uuid NOT NULL PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    place_id uuid NOT NULL,
    rating numeric(38,2) NOT NULL,
    content text,
    created_at timestamp without time zone NOT NULL DEFAULT now(),
    updated_at timestamp without time zone NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_review_account_place_unique
    ON public.review USING btree (account_id, place_id);

CREATE INDEX IF NOT EXISTS idx_review_place_created
    ON public.review (place_id, created_at DESC);

CREATE TABLE IF NOT EXISTS public.saved_itinerary (
    id uuid NOT NULL PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    itinerary_id uuid NOT NULL REFERENCES public.itinerary (id) ON DELETE CASCADE,
    saved_at timestamp without time zone NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_saved_itinerary_unique
    ON public.saved_itinerary USING btree (account_id, itinerary_id);

CREATE TABLE IF NOT EXISTS public.report (
    id uuid NOT NULL PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    reported_account_id uuid REFERENCES public.account (id) ON DELETE SET NULL,
    report_type character varying(50) NOT NULL,
    status character varying(32) NOT NULL,
    content text,
    resolved_at timestamp without time zone,
    created_at timestamp without time zone NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.vote (
    id uuid NOT NULL PRIMARY KEY,
    resource_id uuid NOT NULL,
    resource_type character varying(50) NOT NULL,
    account_id uuid NOT NULL REFERENCES public.account (id) ON DELETE CASCADE,
    vote_type character varying(32) NOT NULL,
    created_at timestamp without time zone NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_vote_unique
    ON public.vote USING btree (resource_id, resource_type, account_id);
