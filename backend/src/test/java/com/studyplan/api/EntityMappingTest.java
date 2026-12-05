package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.TableFieldInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.studyplan.support.ApiTestBase;

/**
 * 34 张表都有实体类与 Mapper，且实体字段与表的列一一对应（多一列、少一列都会失败）；
 * 每个 Mapper 都对真实库执行一次查询，确认生成的 SQL 可用。
 */
class EntityMappingTest extends ApiTestBase {

    @Autowired
    private ApplicationContext context;

    @Test
    void everyTableHasAnEntityWithMatchingColumns() {
        Map<String, Set<String>> dbColumns = new TreeMap<>();
        jdbc.queryForList("""
                SELECT TABLE_NAME, COLUMN_NAME FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() ORDER BY TABLE_NAME, ORDINAL_POSITION
                """).forEach(r -> dbColumns.computeIfAbsent((String) r.get("TABLE_NAME"), k -> new TreeSet<>())
                .add((String) r.get("COLUMN_NAME")));
        assertThat(dbColumns).hasSize(34);

        Map<String, TableInfo> entities = TableInfoHelper.getTableInfos().stream()
                .collect(Collectors.toMap(t -> t.getTableName().replace("`", ""), t -> t));
        assertThat(entities.keySet()).containsExactlyInAnyOrderElementsOf(dbColumns.keySet());

        dbColumns.forEach((table, columns) -> {
            TableInfo info = entities.get(table);
            Set<String> mapped = new HashSet<>();
            mapped.add(info.getKeyColumn());
            info.getFieldList().stream().map(TableFieldInfo::getColumn).forEach(mapped::add);
            assertThat(new TreeSet<>(mapped)).as("表 %s 的列与实体 %s 的字段", table, info.getEntityType().getSimpleName())
                    .isEqualTo(columns);
        });
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void everyMapperCanQueryItsTable() {
        Map<String, BaseMapper> mappers = context.getBeansOfType(BaseMapper.class);
        assertThat(mappers).hasSize(34);
        for (BaseMapper mapper : mappers.values()) {
            List rows = mapper.selectList(null);
            assertThat(rows).isNotNull();
        }
    }
}
