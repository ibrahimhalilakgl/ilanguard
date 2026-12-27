package com.ilanguard.listing;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ilanguard.rules.ListingStatus;

public interface ListingRepository extends JpaRepository<Listing, Long> {

    List<Listing> findAllByOrderByCreatedAtDescIdDesc();

    List<Listing> findByStatusOrderByCreatedAtDescIdDesc(ListingStatus status);
}
