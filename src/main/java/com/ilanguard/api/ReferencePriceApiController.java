package com.ilanguard.api;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ilanguard.reference.ReferencePrice;
import com.ilanguard.reference.ReferencePriceRepository;

@RestController
@RequestMapping("/api/reference-prices")
public class ReferencePriceApiController {

    public record ReferencePriceResponse(String brand, String model, int modelYear, BigDecimal averagePrice) {

        static ReferencePriceResponse from(ReferencePrice price) {
            return new ReferencePriceResponse(
                    price.getBrand(), price.getModel(), price.getModelYear(), price.getAveragePrice());
        }
    }

    private final ReferencePriceRepository repository;

    public ReferencePriceApiController(ReferencePriceRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    public List<ReferencePriceResponse> list() {
        return repository.findAll(Sort.by("brand", "model", "modelYear")).stream()
                .map(ReferencePriceResponse::from)
                .toList();
    }
}
