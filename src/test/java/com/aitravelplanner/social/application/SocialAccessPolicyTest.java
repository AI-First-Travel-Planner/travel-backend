package com.aitravelplanner.social.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.itinerary.persistence.ItineraryEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryRepository;
import com.aitravelplanner.social.persistence.CommunityPostEntity;
import com.aitravelplanner.social.persistence.CommunityPostRepository;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.Trip;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Quy tắc truy cập dùng chung của Social: bài riêng tư chỉ chủ bài; lịch trình chỉ chủ chuyến hoặc đang chia sẻ công khai. */
class SocialAccessPolicyTest {

    private static final UUID OWNER = UUID.fromString("0192f000-0000-7000-8000-0000000000a1");
    private static final UUID OTHER = UUID.fromString("0192f000-0000-7000-8000-0000000000b2");
    private static final UUID POST_ID = UUID.fromString("0192f000-0000-7000-8000-0000000000c3");
    private static final UUID ITINERARY_ID = UUID.fromString("0192f000-0000-7000-8000-0000000000d4");
    private static final UUID TRIP_ID = UUID.fromString("0192f000-0000-7000-8000-0000000000e5");

    private CommunityPostRepository posts;
    private ItineraryRepository itineraries;
    private TripService trips;
    private SocialAccessPolicy policy;

    @BeforeEach
    void setUp() {
        posts = mock(CommunityPostRepository.class);
        itineraries = mock(ItineraryRepository.class);
        trips = mock(TripService.class);
        policy = new SocialAccessPolicy(posts, itineraries, trips);
    }

    private static CommunityPostEntity post(boolean isPublic) {
        return CommunityPostEntity.builder().id(POST_ID).accountId(OWNER).title("t").content("c")
                .isPublic(isPublic).build();
    }

    private void itineraryOwnedBy(UUID owner) {
        ItineraryEntity itinerary = mock(ItineraryEntity.class);
        when(itinerary.getTripId()).thenReturn(TRIP_ID);
        when(itineraries.findById(ITINERARY_ID)).thenReturn(Optional.of(itinerary));
        when(trips.get(any(), anyString())).thenThrow(new ApiException(ErrorCode.TRIP_NOT_FOUND));
        doReturn(mock(Trip.class)).when(trips).get(new AccountRef(owner), TRIP_ID.toString());
    }

    @Test
    void publicPost_visibleToEveryone() {
        when(posts.findById(POST_ID)).thenReturn(Optional.of(post(true)));

        assertThat(policy.requireVisiblePost(POST_ID, OTHER).getId()).isEqualTo(POST_ID);
        assertThat(policy.requireVisiblePost(POST_ID, OWNER).getId()).isEqualTo(POST_ID);
    }

    @Test
    void privatePost_visibleToOwner() {
        when(posts.findById(POST_ID)).thenReturn(Optional.of(post(false)));

        assertThat(policy.requireVisiblePost(POST_ID, OWNER).getId()).isEqualTo(POST_ID);
    }

    @Test
    void privatePost_isNotFoundForOthers_notForbidden_soExistenceIsNotLeaked() {
        when(posts.findById(POST_ID)).thenReturn(Optional.of(post(false)));

        assertThatThrownBy(() -> policy.requireVisiblePost(POST_ID, OTHER))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.COMMON_NOT_FOUND));
    }

    @Test
    void missingPost_isNotFound() {
        when(posts.findById(POST_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> policy.requireVisiblePost(POST_ID, OWNER))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.COMMON_NOT_FOUND));
    }

    @Test
    void ownedPost_rejectsVisibleNonOwnerWith403() {
        when(posts.findById(POST_ID)).thenReturn(Optional.of(post(true)));

        assertThat(policy.requireOwnedPost(POST_ID, OWNER).getId()).isEqualTo(POST_ID);
        assertThatThrownBy(() -> policy.requireOwnedPost(POST_ID, OTHER))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.UNAUTHORIZED));
    }

    @Test
    void ownedPost_hidesPrivatePostFromNonOwnerWith404() {
        when(posts.findById(POST_ID)).thenReturn(Optional.of(post(false)));

        assertThatThrownBy(() -> policy.requireOwnedPost(POST_ID, OTHER))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.COMMON_NOT_FOUND));
    }

    @Test
    void ownedItinerary_onlyForTripOwner() {
        itineraryOwnedBy(OWNER);

        assertThat(policy.requireOwnedItinerary(ITINERARY_ID, OWNER)).isNotNull();
        assertThatThrownBy(() -> policy.requireOwnedItinerary(ITINERARY_ID, OTHER))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.ITINERARY_NOT_FOUND));
    }

    @Test
    void ownedItinerary_missingIsNotFound() {
        when(itineraries.findById(ITINERARY_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> policy.requireOwnedItinerary(ITINERARY_ID, OWNER))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.ITINERARY_NOT_FOUND));
    }

    @Test
    void accessibleItinerary_ownerMaySaveEvenWhenNotShared() {
        itineraryOwnedBy(OWNER);
        when(posts.existsByItineraryIdAndIsPublic(ITINERARY_ID, true)).thenReturn(false);

        assertThat(policy.requireAccessibleItinerary(ITINERARY_ID, OWNER)).isNotNull();
    }

    @Test
    void accessibleItinerary_privateItineraryOfOthersIsNotFound() {
        itineraryOwnedBy(OWNER);
        when(posts.existsByItineraryIdAndIsPublic(ITINERARY_ID, true)).thenReturn(false);

        assertThatThrownBy(() -> policy.requireAccessibleItinerary(ITINERARY_ID, OTHER))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.ITINERARY_NOT_FOUND));
    }

    @Test
    void accessibleItinerary_publiclySharedIsAccessibleToOthers() {
        itineraryOwnedBy(OWNER);
        when(posts.existsByItineraryIdAndIsPublic(ITINERARY_ID, true)).thenReturn(true);

        assertThat(policy.requireAccessibleItinerary(ITINERARY_ID, OTHER)).isNotNull();
    }
}
