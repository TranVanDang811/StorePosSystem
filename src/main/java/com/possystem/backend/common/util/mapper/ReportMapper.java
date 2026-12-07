package com.possystem.backend.common.util.mapper;

import com.possystem.backend.common.util.CurrencyUtils;
import com.possystem.backend.report.dto.TopProductDTO;
import org.mapstruct.Mapper;

import java.math.BigDecimal;
import java.util.List;


@Mapper(componentModel = "spring")
public interface ReportMapper {

    default TopProductDTO toTopProductDTO(Object[] row) {
        if (row == null) return null;

        TopProductDTO.TopProductDTOBuilder builder = TopProductDTO.builder()
                .productName(row[0] != null ? row[0].toString() : "")
                .quantity(row[1] != null ? ((Number) row[1]).intValue() : 0)
                .revenue(CurrencyUtils.toBigDecimal(row[2]));

        if (row.length > 3 && row[3] != null) {
            builder.categoryName(row[3].toString());
        }
        if (row.length > 4 && row[4] != null) {
            builder.imageUrl(row[4].toString());
        }
        if (row.length > 5 && row[5] != null) {
            builder.price(CurrencyUtils.toBigDecimal(row[5]));
        }
        if (row.length > 6 && row[6] != null) {
            builder.currentStock(((Number) row[6]).intValue());
        }
        if (row.length > 7 && row[7] != null) {
            builder.productId((String) row[7]);
        }

        return builder.build();
    }

    List<TopProductDTO> toTopProductDTOList(List<Object[]> rows);

}

