package com.meetbowl.application.minutes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.meetbowl.common.exception.BusinessException;
import com.meetbowl.common.exception.ErrorCode;
import com.meetbowl.domain.meeting.AttendanceStatus;
import com.meetbowl.domain.meeting.AttendeeRole;
import com.meetbowl.domain.meeting.MeetingAttendee;
import com.meetbowl.domain.meeting.MeetingAttendeeRepositoryPort;
import com.meetbowl.domain.minutes.Minutes;
import com.meetbowl.domain.minutes.MinutesFavorite;
import com.meetbowl.domain.minutes.MinutesFavoriteRepositoryPort;
import com.meetbowl.domain.minutes.MinutesRepositoryPort;
import com.meetbowl.domain.minutes.MinutesStatus;

class MinutesFavoriteUseCaseTest {

    @Test
    void getMinutesListMarksFavorite() {
        Fixture fixture = new Fixture();
        fixture.favoriteRepository.save(
                MinutesFavorite.create(fixture.reviewerUserId, fixture.repository.minutes.id()));
        MinutesMeetingMetadataAssembler metadataAssembler =
                mock(MinutesMeetingMetadataAssembler.class);
        when(metadataAssembler.assemble(List.of(fixture.meetingId), fixture.organizationId))
                .thenReturn(
                        Map.of(
                                fixture.meetingId,
                                new MinutesMeetingMetadata(
                                        "주간 회의",
                                        null,
                                        null,
                                        3,
                                        fixture.reviewerUserId,
                                        "검토자",
                                        "프로덕트팀")));
        GetMinutesListUseCase useCase =
                new GetMinutesListUseCase(
                        fixture.repository,
                        fixture.favoriteRepository,
                        fixture.attendeeRepository,
                        metadataAssembler);

        List<MinutesListItemResult> results =
                useCase.execute(fixture.reviewerUserId, fixture.organizationId, null, false);

        assertEquals(1, results.size());
        assertEquals(fixture.repository.minutes.id(), results.get(0).minutesId());
        assertEquals(true, results.get(0).favorite());
        assertEquals("주간 회의", results.get(0).meetingTitle());
        assertEquals("검토자", results.get(0).reviewerName());
    }

    @Test
    void getMinutesListExcludesMeetingsWhereUserIsNotAttendee() {
        Fixture fixture = new Fixture();
        fixture.attendeeRepository.attendeeMeetingIds = List.of(UUID.randomUUID());
        GetMinutesListUseCase useCase =
                new GetMinutesListUseCase(
                        fixture.repository,
                        fixture.favoriteRepository,
                        fixture.attendeeRepository,
                        mock(MinutesMeetingMetadataAssembler.class));

        List<MinutesListItemResult> results =
                useCase.execute(fixture.reviewerUserId, fixture.organizationId, null, false);

        assertEquals(0, results.size());
    }

    @Test
    void getMinutesListCanReturnOnlyFavorites() {
        Fixture fixture = new Fixture();
        GetMinutesListUseCase useCase =
                new GetMinutesListUseCase(
                        fixture.repository,
                        fixture.favoriteRepository,
                        fixture.attendeeRepository,
                        mock(MinutesMeetingMetadataAssembler.class));

        List<MinutesListItemResult> withoutFavorite =
                useCase.execute(fixture.reviewerUserId, fixture.organizationId, null, true);

        assertEquals(0, withoutFavorite.size());

        fixture.favoriteRepository.save(
                MinutesFavorite.create(fixture.reviewerUserId, fixture.repository.minutes.id()));

        List<MinutesListItemResult> withFavorite =
                useCase.execute(fixture.reviewerUserId, fixture.organizationId, null, true);

        assertEquals(1, withFavorite.size());
        assertEquals(true, withFavorite.get(0).favorite());
    }

    @Test
    void getMinutesListHidesDraftFromNonReviewerAndShowsApprovedMinutes() {
        Fixture fixture = new Fixture();
        UUID participantUserId = UUID.randomUUID();
        MinutesMeetingMetadataAssembler metadataAssembler =
                mock(MinutesMeetingMetadataAssembler.class);
        when(metadataAssembler.assemble(List.of(), fixture.organizationId)).thenReturn(Map.of());
        when(metadataAssembler.assemble(List.of(fixture.meetingId), fixture.organizationId))
                .thenReturn(Map.of());
        GetMinutesListUseCase useCase =
                new GetMinutesListUseCase(
                        fixture.repository,
                        fixture.favoriteRepository,
                        fixture.attendeeRepository,
                        metadataAssembler);

        List<MinutesListItemResult> draftResults =
                useCase.execute(participantUserId, fixture.organizationId, null, false);

        assertEquals(0, draftResults.size());

        fixture.repository.minutes =
                fixture.repository.minutes.approve(fixture.reviewerUserId, fixture.now);

        List<MinutesListItemResult> approvedResults =
                useCase.execute(participantUserId, fixture.organizationId, null, false);

        assertEquals(1, approvedResults.size());
        assertEquals("APPROVED", approvedResults.get(0).status());
    }

    @Test
    void addMinutesFavoriteIsIdempotent() {
        Fixture fixture = new Fixture();
        AddMinutesFavoriteUseCase useCase =
                new AddMinutesFavoriteUseCase(
                        fixture.repository, fixture.favoriteRepository, fixture.attendeeRepository);

        useCase.execute(
                fixture.reviewerUserId, fixture.organizationId, fixture.repository.minutes.id());
        useCase.execute(
                fixture.reviewerUserId, fixture.organizationId, fixture.repository.minutes.id());

        assertEquals(1, fixture.favoriteRepository.favorites.size());
    }

    @Test
    void otherOrganizationCannotFavoriteMinutes() {
        Fixture fixture = new Fixture();
        AddMinutesFavoriteUseCase useCase =
                new AddMinutesFavoriteUseCase(
                        fixture.repository, fixture.favoriteRepository, fixture.attendeeRepository);

        BusinessException exception =
                assertThrows(
                        BusinessException.class,
                        () ->
                                useCase.execute(
                                        fixture.reviewerUserId,
                                        UUID.randomUUID(),
                                        fixture.repository.minutes.id()));

        assertEquals(ErrorCode.COMMON_FORBIDDEN, exception.errorCode());
    }

    @Test
    void nonParticipantCannotFavoriteMinutes() {
        Fixture fixture = new Fixture();
        UUID nonParticipantUserId = UUID.randomUUID();
        fixture.repository.minutes =
                fixture.repository.minutes.approve(fixture.reviewerUserId, fixture.now);
        AddMinutesFavoriteUseCase useCase =
                new AddMinutesFavoriteUseCase(
                        fixture.repository, fixture.favoriteRepository, fixture.attendeeRepository);

        BusinessException exception =
                assertThrows(
                        BusinessException.class,
                        () ->
                                useCase.execute(
                                        nonParticipantUserId,
                                        fixture.organizationId,
                                        fixture.repository.minutes.id()));

        assertEquals(ErrorCode.COMMON_FORBIDDEN, exception.errorCode());
    }

    private static class Fixture {

        private final UUID meetingId = UUID.randomUUID();
        private final UUID organizationId = UUID.randomUUID();
        private final UUID reviewerUserId = UUID.randomUUID();
        private final java.time.Instant now = java.time.Instant.parse("2099-01-01T01:00:00Z");
        private final FakeMinutesRepository repository =
                new FakeMinutesRepository(
                        Minutes.of(
                                UUID.randomUUID(),
                                meetingId,
                                organizationId,
                                reviewerUserId,
                                MinutesStatus.DRAFT,
                                "회의 요약",
                                "회의록 본문",
                                "model",
                                "minutes-v1",
                                null,
                                null,
                                null));
        private final FakeMinutesFavoriteRepository favoriteRepository =
                new FakeMinutesFavoriteRepository();
        private final FakeMeetingAttendeeRepository attendeeRepository =
                new FakeMeetingAttendeeRepository(meetingId, reviewerUserId);
    }

    private static class FakeMeetingAttendeeRepository implements MeetingAttendeeRepositoryPort {

        private List<UUID> attendeeMeetingIds;
        private final UUID attendeeUserId;

        private FakeMeetingAttendeeRepository(UUID meetingId, UUID attendeeUserId) {
            this.attendeeMeetingIds = List.of(meetingId);
            this.attendeeUserId = attendeeUserId;
        }

        @Override
        public MeetingAttendee save(MeetingAttendee attendee) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<MeetingAttendee> saveAll(List<MeetingAttendee> attendees) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<MeetingAttendee> findByMeetingId(UUID meetingId) {
            return attendeeMeetingIds.contains(meetingId)
                    ? List.of(
                            MeetingAttendee.of(
                                    UUID.randomUUID(),
                                    meetingId,
                                    attendeeUserId,
                                    AttendeeRole.PARTICIPANT,
                                    AttendanceStatus.ACCEPTED))
                    : List.of();
        }

        @Override
        public List<MeetingAttendee> findByMeetingIds(java.util.Collection<UUID> meetingIds) {
            return List.of();
        }

        @Override
        public List<MeetingAttendee> findByUserId(UUID userId) {
            return attendeeMeetingIds.stream()
                    .map(
                            meetingId ->
                                    MeetingAttendee.of(
                                            UUID.randomUUID(),
                                            meetingId,
                                            userId,
                                            AttendeeRole.PARTICIPANT,
                                            AttendanceStatus.ACCEPTED))
                    .toList();
        }

        @Override
        public Optional<UUID> findReviewerUserId(UUID meetingId) {
            return Optional.empty();
        }

        @Override
        public void deleteByMeetingId(UUID meetingId) {
            throw new UnsupportedOperationException();
        }
    }

    private static class FakeMinutesRepository implements MinutesRepositoryPort {

        private Minutes minutes;

        private FakeMinutesRepository(Minutes minutes) {
            this.minutes = minutes;
        }

        @Override
        public Minutes save(Minutes minutes) {
            this.minutes = minutes;
            return minutes;
        }

        @Override
        public Optional<Minutes> findById(UUID minutesId) {
            return Optional.ofNullable(minutes).filter(value -> value.id().equals(minutesId));
        }

        @Override
        public Optional<Minutes> findByMeetingId(UUID meetingId) {
            return Optional.ofNullable(minutes)
                    .filter(value -> value.meetingId().equals(meetingId));
        }

        @Override
        public List<Minutes> findByOrganizationId(UUID organizationId) {
            return Optional.ofNullable(minutes)
                    .filter(value -> value.organizationId().equals(organizationId))
                    .stream()
                    .toList();
        }

        @Override
        public List<Minutes> findByOrganizationIdAndMeetingIds(
                UUID organizationId, Set<UUID> meetingIds) {
            return findByOrganizationId(organizationId).stream()
                    .filter(value -> meetingIds.contains(value.meetingId()))
                    .toList();
        }

        @Override
        public List<Minutes> searchByOrganizationId(UUID organizationId, String keyword) {
            return findByOrganizationId(organizationId).stream()
                    .filter(
                            value ->
                                    value.summary().contains(keyword)
                                            || value.content().contains(keyword))
                    .toList();
        }

        @Override
        public List<Minutes> searchByOrganizationIdAndMeetingIds(
                UUID organizationId, Set<UUID> meetingIds, String keyword) {
            return searchByOrganizationId(organizationId, keyword).stream()
                    .filter(value -> meetingIds.contains(value.meetingId()))
                    .toList();
        }

        @Override
        public boolean existsByMeetingId(UUID meetingId) {
            return findByMeetingId(meetingId).isPresent();
        }
    }

    private static class FakeMinutesFavoriteRepository implements MinutesFavoriteRepositoryPort {

        private final Map<UUID, MinutesFavorite> favorites = new LinkedHashMap<>();

        @Override
        public MinutesFavorite save(MinutesFavorite favorite) {
            MinutesFavorite saved =
                    MinutesFavorite.of(
                            favorite.id() == null ? UUID.randomUUID() : favorite.id(),
                            favorite.userId(),
                            favorite.minutesId());
            favorites.put(saved.id(), saved);
            return saved;
        }

        @Override
        public Optional<MinutesFavorite> findByUserIdAndMinutesId(UUID userId, UUID minutesId) {
            return favorites.values().stream()
                    .filter(
                            favorite ->
                                    favorite.userId().equals(userId)
                                            && favorite.minutesId().equals(minutesId))
                    .findFirst();
        }

        @Override
        public List<MinutesFavorite> findByUserId(UUID userId) {
            return favorites.values().stream()
                    .filter(favorite -> favorite.userId().equals(userId))
                    .toList();
        }

        @Override
        public void deleteByUserIdAndMinutesId(UUID userId, UUID minutesId) {
            findByUserIdAndMinutesId(userId, minutesId)
                    .ifPresent(favorite -> favorites.remove(favorite.id()));
        }
    }
}
