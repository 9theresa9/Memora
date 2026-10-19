package com.jianzhang.journal.shared.adapter.jdbc;

import java.sql.*;
import java.time.*;

/** MySQL DATETIME is stored as UTC; H2's legacy offset-aware column preserves its instant. */
public final class DatabaseTime {
    private DatabaseTime() {}
    public static Instant instant(ResultSet row,int column)throws SQLException {
        if(row.getObject(column)==null)return null;
        if(row.getMetaData().getColumnType(column)==Types.TIMESTAMP_WITH_TIMEZONE)
            return row.getObject(column,OffsetDateTime.class).toInstant();
        return row.getObject(column,LocalDateTime.class).toInstant(ZoneOffset.UTC);
    }
    public static String date(ResultSet row,String column)throws SQLException {
        return instant(row,row.findColumn(column)).atOffset(ZoneOffset.UTC).toLocalDate().toString();
    }
}
