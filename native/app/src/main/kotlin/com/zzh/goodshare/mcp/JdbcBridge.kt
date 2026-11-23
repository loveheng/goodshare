package com.zzh.goodshare.mcp

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteStatement

/** framework SQLite → java.sql.Connection 的最小 JDBC 适配层（T3.5 裁决 A）。
 *
 *  目标：:core `Repository(conn: java.sql.Connection)` 在 Android 上零改动承载（shiguang
 *  AndroidSqlStore 同构思路——平台实现承载 :core，schema/迁移逻辑 100% 复用
 *  [com.zzh.goodshare.core.data.GoodshareSchema]，C3 单源不漂移）。
 *
 *  **面外成员桩以 AGP/Kotlin 实际解析的 java.sql 面为准机械过滤**（2026-11-21）——桌面 JDK
 *  在 Android 面不存在，javap android.jar 与编译器解析面不一致时以编译器报错为真值
 *  （lessons 前置【jca-分叉】同族教训）。Repository/GoodshareSchema 实测使用面手写实现，
 *  面外一律 UnsupportedOperationException（fail-fast，禁静默错语义）。
 *
 *  口径（对齐 shiguang AndroidSqlStore 真机实证 2026-11-15）：
 *  - **单连接制**：不开 WAL flag（框架 WAL 池化读连接不过 OpenHelper 回调、busy_timeout
 *    回落默认 2500）——PRAGMA 在 onConfigure 显式落（rawQuery + moveToFirst 触发懒执行）。
 *  - **Cursor 初始位 = -1（beforeFirst）**：next() 直即 moveToNext。
 *  - 事务：setAutoCommit(false) 仅在**无框架事务在途**时 beginTransactionNonExclusive
 *    （OpenHelper 回调内框架事务已在途，嵌套 begin 会抛——自动提交语义 no-op，语句落
 *    框架事务，GoodshareSchema.open 在回调内直跑零漂移）。
 *  - 参数绑定：SELECT 走 rawQuery（String[] 形参，数值经列亲和转换）；blob 形参仅
 *    INSERT/UPDATE → SQLiteStatement bindBlob 通道（面外即抛——fail-fast）。
 */
private fun unsupported(what: String): Nothing = throw UnsupportedOperationException("$what（面外方法，禁静默错语义）")

// ── Connection ──

class FrameworkJdbcConnection(private val db: SQLiteDatabase) : java.sql.Connection {

    private var ownTxn = false
    private var closed = false

    override fun prepareStatement(sql: String): java.sql.PreparedStatement =
        FrameworkPreparedStatement(db, sql)

    override fun createStatement(): java.sql.Statement = FrameworkStatement(db)

    override fun getAutoCommit(): Boolean = !ownTxn

    override fun setAutoCommit(autoCommit: Boolean) {
        assertOpen()
        if (!autoCommit) {
            if (!db.inTransaction()) {
                db.beginTransactionNonExclusive()
                ownTxn = true
            }
        } else if (ownTxn && db.inTransaction()) {
            db.endTransaction()
            ownTxn = false
        }
    }

    override fun commit() {
        assertOpen()
        if (ownTxn && db.inTransaction()) {
            db.setTransactionSuccessful()
            db.endTransaction()
            ownTxn = false
        }
    }

    override fun rollback() {
        assertOpen()
        if (ownTxn && db.inTransaction()) {
            db.endTransaction()
            ownTxn = false
        }
    }

    override fun close() {
        closed = true
    }

    override fun isClosed(): Boolean = closed

    private fun assertOpen() {
        if (closed) throw java.sql.SQLException("connection closed")
    }

    override fun prepareCall(p0: String): java.sql.CallableStatement = unsupported("Connection.prepareCall")
    override fun nativeSQL(p0: String): String = unsupported("Connection.nativeSQL")
    override fun getMetaData(): java.sql.DatabaseMetaData = unsupported("Connection.getMetaData")
    override fun setReadOnly(p0: Boolean) = unsupported("Connection.setReadOnly")
    override fun isReadOnly(): Boolean = unsupported("Connection.isReadOnly")
    override fun setCatalog(p0: String) = unsupported("Connection.setCatalog")
    override fun getCatalog(): String = unsupported("Connection.getCatalog")
    override fun setTransactionIsolation(p0: Int) = unsupported("Connection.setTransactionIsolation")
    override fun getTransactionIsolation(): Int = unsupported("Connection.getTransactionIsolation")
    override fun getWarnings(): java.sql.SQLWarning = unsupported("Connection.getWarnings")
    override fun clearWarnings() = unsupported("Connection.clearWarnings")
    override fun createStatement(p0: Int, p1: Int): java.sql.Statement = unsupported("Connection.createStatement")
    override fun prepareStatement(p0: String, p1: Int, p2: Int): java.sql.PreparedStatement = unsupported("Connection.prepareStatement")
    override fun prepareCall(p0: String, p1: Int, p2: Int): java.sql.CallableStatement = unsupported("Connection.prepareCall")
    override fun getTypeMap(): MutableMap<String, Class<*>> = unsupported("Connection.getTypeMap")
    override fun setTypeMap(p0: MutableMap<String, Class<*>>) = unsupported("Connection.setTypeMap")
    override fun setHoldability(p0: Int) = unsupported("Connection.setHoldability")
    override fun getHoldability(): Int = unsupported("Connection.getHoldability")
    override fun setSavepoint(): java.sql.Savepoint = unsupported("Connection.setSavepoint")
    override fun setSavepoint(p0: String): java.sql.Savepoint = unsupported("Connection.setSavepoint")
    override fun rollback(p0: java.sql.Savepoint) = unsupported("Connection.rollback")
    override fun releaseSavepoint(p0: java.sql.Savepoint) = unsupported("Connection.releaseSavepoint")
    override fun createStatement(p0: Int, p1: Int, p2: Int): java.sql.Statement = unsupported("Connection.createStatement")
    override fun prepareStatement(p0: String, p1: Int, p2: Int, p3: Int): java.sql.PreparedStatement = unsupported("Connection.prepareStatement")
    override fun prepareCall(p0: String, p1: Int, p2: Int, p3: Int): java.sql.CallableStatement = unsupported("Connection.prepareCall")
    override fun prepareStatement(p0: String, p1: Int): java.sql.PreparedStatement = unsupported("Connection.prepareStatement")
    override fun prepareStatement(p0: String, p1: IntArray): java.sql.PreparedStatement = unsupported("Connection.prepareStatement")
    override fun prepareStatement(p0: String, p1: Array<String>): java.sql.PreparedStatement = unsupported("Connection.prepareStatement")
    override fun createClob(): java.sql.Clob = unsupported("Connection.createClob")
    override fun createBlob(): java.sql.Blob = unsupported("Connection.createBlob")
    override fun createNClob(): java.sql.NClob = unsupported("Connection.createNClob")
    override fun createSQLXML(): java.sql.SQLXML = unsupported("Connection.createSQLXML")
    override fun isValid(p0: Int): Boolean = unsupported("Connection.isValid")
    override fun setClientInfo(p0: String, p1: String) = unsupported("Connection.setClientInfo")
    override fun setClientInfo(p0: java.util.Properties) = unsupported("Connection.setClientInfo")
    override fun getClientInfo(p0: String): String = unsupported("Connection.getClientInfo")
    override fun getClientInfo(): java.util.Properties = unsupported("Connection.getClientInfo")
    override fun createArrayOf(p0: String, p1: Array<Any?>): java.sql.Array = unsupported("Connection.createArrayOf")
    override fun createStruct(p0: String, p1: Array<Any?>): java.sql.Struct = unsupported("Connection.createStruct")
    override fun isWrapperFor(p0: Class<*>): Boolean = unsupported("Connection.isWrapperFor")
    override fun <T : Any?> unwrap(p0: Class<T>): T = unsupported("Connection.unwrap")

}

// ── Statement（PRAGMA / DDL） ──

private class FrameworkStatement(private val db: SQLiteDatabase) : java.sql.Statement {

    override fun executeQuery(sql: String): java.sql.ResultSet =
        FrameworkResultSet(db.rawQuery(sql, null))

    override fun executeUpdate(sql: String): Int {
        // DML 走 compileStatement 回真行数（同 PreparedStatement 通道）；DDL/PRAGMA 走智能执行回 0
        val head = sql.trimStart().uppercase()
        if (head.startsWith("PRAGMA") || head.startsWith("CREATE") ||
            head.startsWith("DROP") || head.startsWith("ALTER")
        ) {
            execSqlSmart(sql)
            return 0
        }
        val st: SQLiteStatement = db.compileStatement(sql)
        return try {
            st.executeUpdateDelete()
        } finally {
            st.close()
        }
    }

    /** DDL/PRAGMA 兼容口（GoodshareSchema.createAll 走 Statement.execute 逐句建面）。 */
    override fun execute(sql: String): Boolean {
        execSqlSmart(sql)
        return false
    }

    /** 智能执行：带赋值 PRAGMA（busy_timeout/journal_mode 等）返回结果行——execSQL
     *  拒结果集语句（真机实证 SQLiteException code 0），须 rawQuery + moveToFirst
     *  触发懒执行（Dart onOpen 注释同款告诫，shiguang AndroidSqlStore 同款处理）。 */
    private fun execSqlSmart(sql: String) {
        if (sql.trimStart().uppercase().startsWith("PRAGMA")) {
            db.rawQuery(sql, null).use { c -> c.moveToFirst() }
        } else {
            db.execSQL(sql)
        }
    }

    override fun getUpdateCount(): Int = -1
    override fun getMoreResults(): Boolean = false
    override fun close() {}
    override fun getWarnings(): java.sql.SQLWarning? = null
    override fun clearWarnings() {}
    override fun isClosed(): Boolean = false
    override fun isWrapperFor(p0: Class<*>): Boolean = unsupported("Statement.isWrapperFor")
    override fun <T : Any?> unwrap(p0: Class<T>): T = unsupported("Statement.unwrap")
    override fun setFetchDirection(direction: Int) {}
    override fun getFetchDirection(): Int = java.sql.ResultSet.FETCH_FORWARD
    override fun setFetchSize(rows: Int) {}
    override fun getFetchSize(): Int = 0
    override fun getResultSetType(): Int = java.sql.ResultSet.TYPE_FORWARD_ONLY
    override fun setEscapeProcessing(enable: Boolean) {}
    override fun getMaxFieldSize(): Int = 0
    override fun getMaxRows(): Int = 0
    override fun getQueryTimeout(): Int = 0
    override fun setPoolable(poolable: Boolean) {}
    override fun isPoolable(): Boolean = false

    override fun setMaxFieldSize(p0: Int) = unsupported("Statement.setMaxFieldSize")
    override fun setMaxRows(p0: Int) = unsupported("Statement.setMaxRows")
    override fun setQueryTimeout(p0: Int) = unsupported("Statement.setQueryTimeout")
    override fun cancel() = unsupported("Statement.cancel")
    override fun setCursorName(p0: String) = unsupported("Statement.setCursorName")
    override fun getResultSet(): java.sql.ResultSet = unsupported("Statement.getResultSet")
    override fun getResultSetConcurrency(): Int = unsupported("Statement.getResultSetConcurrency")
    override fun addBatch(p0: String) = unsupported("Statement.addBatch")
    override fun clearBatch() = unsupported("Statement.clearBatch")
    override fun executeBatch(): IntArray = unsupported("Statement.executeBatch")
    override fun getConnection(): java.sql.Connection = unsupported("Statement.getConnection")
    override fun getMoreResults(p0: Int): Boolean = unsupported("Statement.getMoreResults")
    override fun getGeneratedKeys(): java.sql.ResultSet = unsupported("Statement.getGeneratedKeys")
    override fun executeUpdate(p0: String, p1: Int): Int = unsupported("Statement.executeUpdate")
    override fun executeUpdate(p0: String, p1: IntArray): Int = unsupported("Statement.executeUpdate")
    override fun executeUpdate(p0: String, p1: Array<String>): Int = unsupported("Statement.executeUpdate")
    override fun execute(p0: String, p1: Int): Boolean = unsupported("Statement.execute")
    override fun execute(p0: String, p1: IntArray): Boolean = unsupported("Statement.execute")
    override fun execute(p0: String, p1: Array<String>): Boolean = unsupported("Statement.execute")
    override fun getResultSetHoldability(): Int = unsupported("Statement.getResultSetHoldability")

}

// ── PreparedStatement（Repository 主通道） ──

private class FrameworkPreparedStatement(
    private val db: SQLiteDatabase,
    private val sql: String,
) : java.sql.PreparedStatement {

    /** 绑定序参（1-based → index-1）；blob 仅 INSERT/UPDATE 通道（executeQuery 内 fail-fast）。 */
    private val binds = mutableListOf<Any?>()

    private fun set(index: Int, v: Any?) {
        while (binds.size < index) binds.add(null)
        binds[index - 1] = v
    }

    override fun setString(parameterIndex: Int, x: String?) = set(parameterIndex, x)
    override fun setLong(parameterIndex: Int, x: Long) = set(parameterIndex, x)
    override fun setInt(parameterIndex: Int, x: Int) = set(parameterIndex, x)
    override fun setBytes(parameterIndex: Int, x: ByteArray?) = set(parameterIndex, x)
    override fun setObject(parameterIndex: Int, x: Any?) = set(parameterIndex, x)
    override fun setBoolean(parameterIndex: Int, x: Boolean) = set(parameterIndex, if (x) 1L else 0L)
    override fun setByte(parameterIndex: Int, x: Byte) = set(parameterIndex, x.toLong())
    override fun setShort(parameterIndex: Int, x: Short) = set(parameterIndex, x.toLong())
    override fun setFloat(parameterIndex: Int, x: Float) = set(parameterIndex, x.toDouble())
    override fun setDouble(parameterIndex: Int, x: Double) = set(parameterIndex, x)
    override fun setNull(parameterIndex: Int, sqlType: Int) = set(parameterIndex, null)
    override fun setNull(parameterIndex: Int, sqlType: Int, typeName: String?) = set(parameterIndex, null)

    private fun assertArgsMatch() {
        val expected = sql.count { it == '?' }
        if (binds.size != expected) {
            throw java.sql.SQLException("参数数不符: 期望 $expected 绑定 ${binds.size}（$sql）")
        }
    }

    override fun executeQuery(): java.sql.ResultSet {
        assertArgsMatch()
        if (binds.any { it is ByteArray }) {
            throw java.sql.SQLException("SELECT 面不支持 blob 形参（rawQuery String[] 通道）: $sql")
        }
        val args = binds.map { bindArgString(it) }.toTypedArray()
        return FrameworkResultSet(db.rawQuery(sql, args))
    }

    override fun executeUpdate(): Int {
        assertArgsMatch()
        if (sql.trimStart().startsWith("SELECT", ignoreCase = true)) {
            throw java.sql.SQLException("executeUpdate 不接受 SELECT: $sql")
        }
        val st: SQLiteStatement = db.compileStatement(sql)
        return try {
            binds.forEachIndexed { i, v -> bindTo(st, i + 1, v) }
            // 行数必须回真值：动作层 repo.update 以 n>0 判成功（n=0 → 版本冲突误报），
            // 恒 0 = 写真落库但全量报冲突（JdbcBridge 真机实录 2026-11-22，桌面真 JDBC 不可见）。
            if (sql.trimStart().startsWith("INSERT", ignoreCase = true) ||
                sql.trimStart().startsWith("UPDATE", ignoreCase = true) ||
                sql.trimStart().startsWith("DELETE", ignoreCase = true)
            ) {
                st.executeUpdateDelete()
            } else {
                st.execute()
                0
            }
        } finally {
            st.close()
        }
    }

    override fun setObject(parameterIndex: Int, x: Any?, targetSqlType: Int) = unsupported("PreparedStatement.setObject(3)")
    override fun setObject(parameterIndex: Int, x: Any?, targetSqlType: Int, scaleOrLength: Int) = unsupported("PreparedStatement.setObject(4)")
    override fun execute(): Boolean = unsupported("PreparedStatement.execute()")
    override fun addBatch() = unsupported("PreparedStatement.addBatch()")
    override fun getMetaData(): java.sql.ResultSetMetaData = unsupported("PreparedStatement.getMetaData")
    override fun getParameterMetaData(): java.sql.ParameterMetaData = unsupported("PreparedStatement.getParameterMetaData")
    override fun setArray(parameterIndex: Int, x: java.sql.Array?) = unsupported("PreparedStatement.setArray")
    override fun setAsciiStream(parameterIndex: Int, x: java.io.InputStream?) = unsupported("PreparedStatement.setAsciiStream(2)")
    override fun setAsciiStream(parameterIndex: Int, x: java.io.InputStream?, length: Int) = unsupported("PreparedStatement.setAsciiStream(3)")
    override fun setAsciiStream(parameterIndex: Int, x: java.io.InputStream?, length: Long) = unsupported("PreparedStatement.setAsciiStream(3L)")
    override fun setBigDecimal(parameterIndex: Int, x: java.math.BigDecimal?) = unsupported("PreparedStatement.setBigDecimal")
    override fun setBinaryStream(parameterIndex: Int, x: java.io.InputStream?) = unsupported("PreparedStatement.setBinaryStream(2)")
    override fun setBinaryStream(parameterIndex: Int, x: java.io.InputStream?, length: Int) = unsupported("PreparedStatement.setBinaryStream(3)")
    override fun setBinaryStream(parameterIndex: Int, x: java.io.InputStream?, length: Long) = unsupported("PreparedStatement.setBinaryStream(3L)")
    override fun setBlob(parameterIndex: Int, x: java.io.InputStream?) = unsupported("PreparedStatement.setBlob(2)")
    override fun setBlob(parameterIndex: Int, x: java.io.InputStream?, length: Long) = unsupported("PreparedStatement.setBlob(3L)")
    override fun setBlob(parameterIndex: Int, x: java.sql.Blob?) = unsupported("PreparedStatement.setBlob(1)")
    override fun setCharacterStream(parameterIndex: Int, reader: java.io.Reader?) = unsupported("PreparedStatement.setCharacterStream(2)")
    override fun setCharacterStream(parameterIndex: Int, reader: java.io.Reader?, length: Int) = unsupported("PreparedStatement.setCharacterStream(3)")
    override fun setCharacterStream(parameterIndex: Int, reader: java.io.Reader?, length: Long) = unsupported("PreparedStatement.setCharacterStream(3L)")
    override fun setClob(parameterIndex: Int, reader: java.io.Reader?) = unsupported("PreparedStatement.setClob(2)")
    override fun setClob(parameterIndex: Int, reader: java.io.Reader?, length: Long) = unsupported("PreparedStatement.setClob(3L)")
    override fun setClob(parameterIndex: Int, x: java.sql.Clob?) = unsupported("PreparedStatement.setClob(1)")
    override fun setDate(parameterIndex: Int, x: java.sql.Date?) = unsupported("PreparedStatement.setDate(1)")
    override fun setDate(parameterIndex: Int, x: java.sql.Date?, cal: java.util.Calendar?) = unsupported("PreparedStatement.setDate(2)")
    override fun setNCharacterStream(parameterIndex: Int, value: java.io.Reader?) = unsupported("PreparedStatement.setNCharacterStream(2)")
    override fun setNCharacterStream(parameterIndex: Int, value: java.io.Reader?, length: Long) = unsupported("PreparedStatement.setNCharacterStream(3L)")
    override fun setNClob(parameterIndex: Int, value: java.io.Reader?) = unsupported("PreparedStatement.setNClob(2)")
    override fun setNClob(parameterIndex: Int, value: java.io.Reader?, length: Long) = unsupported("PreparedStatement.setNClob(3L)")
    override fun setNClob(parameterIndex: Int, value: java.sql.NClob?) = unsupported("PreparedStatement.setNClob(1)")
    override fun setNString(parameterIndex: Int, value: String?) = unsupported("PreparedStatement.setNString")
    override fun setRef(parameterIndex: Int, x: java.sql.Ref?) = unsupported("PreparedStatement.setRef")
    override fun setRowId(parameterIndex: Int, x: java.sql.RowId?) = unsupported("PreparedStatement.setRowId")
    override fun setSQLXML(parameterIndex: Int, xmlObject: java.sql.SQLXML?) = unsupported("PreparedStatement.setSQLXML")
    override fun setTime(parameterIndex: Int, x: java.sql.Time?) = unsupported("PreparedStatement.setTime(1)")
    override fun setTime(parameterIndex: Int, x: java.sql.Time?, cal: java.util.Calendar?) = unsupported("PreparedStatement.setTime(2)")
    override fun setTimestamp(parameterIndex: Int, x: java.sql.Timestamp?) = unsupported("PreparedStatement.setTimestamp(1)")
    override fun setTimestamp(parameterIndex: Int, x: java.sql.Timestamp?, cal: java.util.Calendar?) = unsupported("PreparedStatement.setTimestamp(2)")
    override fun setURL(parameterIndex: Int, x: java.net.URL?) = unsupported("PreparedStatement.setURL")
    override fun setUnicodeStream(parameterIndex: Int, x: java.io.InputStream?, length: Int) = unsupported("PreparedStatement.setUnicodeStream")
    override fun cancel() = unsupported("PreparedStatement.cancel")
    override fun clearBatch() = unsupported("PreparedStatement.clearBatch")
    override fun executeBatch(): IntArray = unsupported("PreparedStatement.executeBatch")
    override fun getConnection(): java.sql.Connection = unsupported("PreparedStatement.getConnection")
    override fun getGeneratedKeys(): java.sql.ResultSet = unsupported("PreparedStatement.getGeneratedKeys")
    override fun getResultSet(): java.sql.ResultSet = unsupported("PreparedStatement.getResultSet")
    override fun getResultSetConcurrency(): Int = unsupported("PreparedStatement.getResultSetConcurrency")
    override fun getResultSetHoldability(): Int = unsupported("PreparedStatement.getResultSetHoldability")
    override fun setCursorName(name: String?) = unsupported("PreparedStatement.setCursorName")
    override fun clearParameters() = binds.clear()
    override fun close() {}
    override fun getMaxFieldSize(): Int = 0
    override fun getMaxRows(): Int = 0
    override fun getQueryTimeout(): Int = 0
    override fun getUpdateCount(): Int = -1
    override fun getMoreResults(): Boolean = false
    override fun getFetchDirection(): Int = java.sql.ResultSet.FETCH_FORWARD
    override fun getFetchSize(): Int = 0
    override fun getResultSetType(): Int = java.sql.ResultSet.TYPE_FORWARD_ONLY
    override fun setEscapeProcessing(enable: Boolean) {}
    override fun setFetchDirection(direction: Int) {}
    override fun setFetchSize(rows: Int) {}
    override fun setPoolable(poolable: Boolean) {}
    override fun isPoolable(): Boolean = false

    override fun getWarnings(): java.sql.SQLWarning? = null
    override fun clearWarnings() {}
    override fun isClosed(): Boolean = false
    override fun isWrapperFor(p0: Class<*>): Boolean = unsupported("PreparedStatement.isWrapperFor")
    override fun <T : Any?> unwrap(p0: Class<T>): T = unsupported("PreparedStatement.unwrap")
    override fun executeQuery(sql: String): java.sql.ResultSet = unsupported("PreparedStatement.executeQuery(sql)")
    override fun executeUpdate(sql: String): Int = unsupported("PreparedStatement.executeUpdate(sql)")
    override fun executeUpdate(sql: String, autoGeneratedKeys: Int): Int = unsupported("PreparedStatement.executeUpdate(sql,keys)")
    override fun executeUpdate(sql: String, columnIndexes: IntArray): Int = unsupported("PreparedStatement.executeUpdate(sql,idx)")
    override fun executeUpdate(sql: String, columnNames: Array<out String>): Int = unsupported("PreparedStatement.executeUpdate(sql,names)")
    override fun getMoreResults(current: Int): Boolean = unsupported("PreparedStatement.getMoreResults(current)")
    override fun execute(sql: String): Boolean = unsupported("PreparedStatement.execute(sql)")
    override fun execute(sql: String, autoGeneratedKeys: Int): Boolean = unsupported("PreparedStatement.execute(sql,keys)")
    override fun execute(sql: String, columnIndexes: IntArray): Boolean = unsupported("PreparedStatement.execute(sql,idx)")
    override fun execute(sql: String, columnNames: Array<out String>): Boolean = unsupported("PreparedStatement.execute(sql,names)")
    override fun addBatch(sql: String) = unsupported("PreparedStatement.addBatch(sql)")
    override fun setMaxFieldSize(max: Int) {}
    override fun setMaxRows(max: Int) {}
    override fun setQueryTimeout(seconds: Int) {}

}
// ── ResultSet（Cursor 包装；rowMap 的 getObject 走类型分派） ──

private class FrameworkResultSet(private val cursor: Cursor) : java.sql.ResultSet {
    override fun close() = cursor.close()
    override fun getWarnings(): java.sql.SQLWarning? = null
    override fun clearWarnings() {}
    override fun isClosed(): Boolean = cursor.isClosed
    override fun findColumn(columnLabel: String): Int = cursor.getColumnIndex(columnLabel) + 1
    override fun setFetchSize(rows: Int) {}
    override fun getFetchSize(): Int = 0
    override fun getType(): Int = java.sql.ResultSet.TYPE_FORWARD_ONLY
    override fun setFetchDirection(direction: Int) {}
    override fun getFetchDirection(): Int = java.sql.ResultSet.FETCH_FORWARD
    override fun getObject(p0: Int, p1: MutableMap<String, Class<*>>): Any? = unsupported("ResultSet.getObject(map)")
    override fun getObject(p0: String, p1: MutableMap<String, Class<*>>): Any? = unsupported("ResultSet.getObject(map,l)")
    override fun isWrapperFor(p0: Class<*>): Boolean = unsupported("ResultSet.isWrapperFor")
    override fun getHoldability(): Int = unsupported("ResultSet.getHoldability")
    override fun getMetaData(): java.sql.ResultSetMetaData = FrameworkResultSetMetaData(cursor)
    override fun <T : Any?> unwrap(p0: Class<T>): T = unsupported("ResultSet.unwrap")

    /** Cursor 初始位 = -1（beforeFirst），next() 直即 moveToNext。 */
    override fun next(): Boolean = cursor.moveToNext()

    override fun getString(columnIndex: Int): String? =
        if (cursor.isNull(columnIndex - 1)) null else cursor.getString(columnIndex - 1)

    override fun getLong(columnIndex: Int): Long =
        if (cursor.isNull(columnIndex - 1)) 0L else cursor.getLong(columnIndex - 1)

    override fun getInt(columnIndex: Int): Int =
        if (cursor.isNull(columnIndex - 1)) 0 else cursor.getInt(columnIndex - 1)

    override fun getObject(columnIndex: Int): Any? {
        if (cursor.isNull(columnIndex - 1)) return null
        return when (cursor.getType(columnIndex - 1)) {
            Cursor.FIELD_TYPE_NULL -> null
            Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(columnIndex - 1)
            Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(columnIndex - 1)
            Cursor.FIELD_TYPE_BLOB -> cursor.getBlob(columnIndex - 1)
            else -> cursor.getString(columnIndex - 1)
        }
    }

    override fun getString(columnLabel: String): String? {
        val i = cursor.getColumnIndex(columnLabel)
        return if (i < 0 || cursor.isNull(i)) null else cursor.getString(i)
    }

    override fun getLong(columnLabel: String): Long {
        val i = cursor.getColumnIndex(columnLabel)
        return if (i < 0 || cursor.isNull(i)) 0L else cursor.getLong(i)
    }

    override fun getInt(columnLabel: String): Int {
        val i = cursor.getColumnIndex(columnLabel)
        return if (i < 0 || cursor.isNull(i)) 0 else cursor.getInt(i)
    }

    override fun getObject(columnLabel: String): Any? {
        val i = cursor.getColumnIndex(columnLabel)
        if (i < 0) return null
        return getObject(i + 1)
    }



    override fun wasNull(): Boolean = unsupported("ResultSet.wasNull")
    override fun getBoolean(p0: Int): Boolean = unsupported("ResultSet.getBoolean")
    override fun getByte(p0: Int): Byte = unsupported("ResultSet.getByte")
    override fun getShort(p0: Int): Short = unsupported("ResultSet.getShort")
    override fun getFloat(p0: Int): Float = unsupported("ResultSet.getFloat")
    override fun getDouble(p0: Int): Double = unsupported("ResultSet.getDouble")
    override fun getBigDecimal(p0: Int, p1: Int): java.math.BigDecimal = unsupported("ResultSet.getBigDecimal")
    override fun getBytes(p0: Int): ByteArray = unsupported("ResultSet.getBytes")
    override fun getDate(p0: Int): java.sql.Date = unsupported("ResultSet.getDate")
    override fun getTime(p0: Int): java.sql.Time = unsupported("ResultSet.getTime")
    override fun getTimestamp(p0: Int): java.sql.Timestamp = unsupported("ResultSet.getTimestamp")
    override fun getAsciiStream(p0: Int): java.io.InputStream = unsupported("ResultSet.getAsciiStream")
    override fun getUnicodeStream(p0: Int): java.io.InputStream = unsupported("ResultSet.getUnicodeStream")
    override fun getBinaryStream(p0: Int): java.io.InputStream = unsupported("ResultSet.getBinaryStream")
    override fun getBoolean(p0: String): Boolean = unsupported("ResultSet.getBoolean")
    override fun getByte(p0: String): Byte = unsupported("ResultSet.getByte")
    override fun getShort(p0: String): Short = unsupported("ResultSet.getShort")
    override fun getFloat(p0: String): Float = unsupported("ResultSet.getFloat")
    override fun getDouble(p0: String): Double = unsupported("ResultSet.getDouble")
    override fun getBigDecimal(p0: String, p1: Int): java.math.BigDecimal = unsupported("ResultSet.getBigDecimal")
    override fun getBytes(p0: String): ByteArray = unsupported("ResultSet.getBytes")
    override fun getDate(p0: String): java.sql.Date = unsupported("ResultSet.getDate")
    override fun getTime(p0: String): java.sql.Time = unsupported("ResultSet.getTime")
    override fun getTimestamp(p0: String): java.sql.Timestamp = unsupported("ResultSet.getTimestamp")
    override fun getAsciiStream(p0: String): java.io.InputStream = unsupported("ResultSet.getAsciiStream")
    override fun getUnicodeStream(p0: String): java.io.InputStream = unsupported("ResultSet.getUnicodeStream")
    override fun getBinaryStream(p0: String): java.io.InputStream = unsupported("ResultSet.getBinaryStream")
    override fun getCursorName(): String = unsupported("ResultSet.getCursorName")
    override fun getCharacterStream(p0: Int): java.io.Reader = unsupported("ResultSet.getCharacterStream")
    override fun getCharacterStream(p0: String): java.io.Reader = unsupported("ResultSet.getCharacterStream")
    override fun getBigDecimal(p0: Int): java.math.BigDecimal = unsupported("ResultSet.getBigDecimal")
    override fun getBigDecimal(p0: String): java.math.BigDecimal = unsupported("ResultSet.getBigDecimal")
    override fun isBeforeFirst(): Boolean = unsupported("ResultSet.isBeforeFirst")
    override fun isAfterLast(): Boolean = unsupported("ResultSet.isAfterLast")
    override fun isFirst(): Boolean = unsupported("ResultSet.isFirst")
    override fun isLast(): Boolean = unsupported("ResultSet.isLast")
    override fun beforeFirst() = unsupported("ResultSet.beforeFirst")
    override fun afterLast() = unsupported("ResultSet.afterLast")
    override fun first(): Boolean = unsupported("ResultSet.first")
    override fun last(): Boolean = unsupported("ResultSet.last")
    override fun getRow(): Int = unsupported("ResultSet.getRow")
    override fun absolute(p0: Int): Boolean = unsupported("ResultSet.absolute")
    override fun relative(p0: Int): Boolean = unsupported("ResultSet.relative")
    override fun previous(): Boolean = unsupported("ResultSet.previous")
    override fun getConcurrency(): Int = unsupported("ResultSet.getConcurrency")
    override fun rowUpdated(): Boolean = unsupported("ResultSet.rowUpdated")
    override fun rowInserted(): Boolean = unsupported("ResultSet.rowInserted")
    override fun rowDeleted(): Boolean = unsupported("ResultSet.rowDeleted")
    override fun updateNull(p0: Int) = unsupported("ResultSet.updateNull")
    override fun updateBoolean(p0: Int, p1: Boolean) = unsupported("ResultSet.updateBoolean")
    override fun updateByte(p0: Int, p1: Byte) = unsupported("ResultSet.updateByte")
    override fun updateShort(p0: Int, p1: Short) = unsupported("ResultSet.updateShort")
    override fun updateInt(p0: Int, p1: Int) = unsupported("ResultSet.updateInt")
    override fun updateLong(p0: Int, p1: Long) = unsupported("ResultSet.updateLong")
    override fun updateFloat(p0: Int, p1: Float) = unsupported("ResultSet.updateFloat")
    override fun updateDouble(p0: Int, p1: Double) = unsupported("ResultSet.updateDouble")
    override fun updateBigDecimal(p0: Int, p1: java.math.BigDecimal) = unsupported("ResultSet.updateBigDecimal")
    override fun updateString(p0: Int, p1: String) = unsupported("ResultSet.updateString")
    override fun updateBytes(p0: Int, p1: ByteArray) = unsupported("ResultSet.updateBytes")
    override fun updateDate(p0: Int, p1: java.sql.Date) = unsupported("ResultSet.updateDate")
    override fun updateTime(p0: Int, p1: java.sql.Time) = unsupported("ResultSet.updateTime")
    override fun updateTimestamp(p0: Int, p1: java.sql.Timestamp) = unsupported("ResultSet.updateTimestamp")
    override fun updateAsciiStream(p0: Int, p1: java.io.InputStream, p2: Int) = unsupported("ResultSet.updateAsciiStream")
    override fun updateBinaryStream(p0: Int, p1: java.io.InputStream, p2: Int) = unsupported("ResultSet.updateBinaryStream")
    override fun updateCharacterStream(p0: Int, p1: java.io.Reader, p2: Int) = unsupported("ResultSet.updateCharacterStream")
    override fun updateObject(p0: Int, p1: Any?, p2: Int) = unsupported("ResultSet.updateObject")
    override fun updateObject(p0: Int, p1: Any?) = unsupported("ResultSet.updateObject")
    override fun updateNull(p0: String) = unsupported("ResultSet.updateNull")
    override fun updateBoolean(p0: String, p1: Boolean) = unsupported("ResultSet.updateBoolean")
    override fun updateByte(p0: String, p1: Byte) = unsupported("ResultSet.updateByte")
    override fun updateShort(p0: String, p1: Short) = unsupported("ResultSet.updateShort")
    override fun updateInt(p0: String, p1: Int) = unsupported("ResultSet.updateInt")
    override fun updateLong(p0: String, p1: Long) = unsupported("ResultSet.updateLong")
    override fun updateFloat(p0: String, p1: Float) = unsupported("ResultSet.updateFloat")
    override fun updateDouble(p0: String, p1: Double) = unsupported("ResultSet.updateDouble")
    override fun updateBigDecimal(p0: String, p1: java.math.BigDecimal) = unsupported("ResultSet.updateBigDecimal")
    override fun updateString(p0: String, p1: String) = unsupported("ResultSet.updateString")
    override fun updateBytes(p0: String, p1: ByteArray) = unsupported("ResultSet.updateBytes")
    override fun updateDate(p0: String, p1: java.sql.Date) = unsupported("ResultSet.updateDate")
    override fun updateTime(p0: String, p1: java.sql.Time) = unsupported("ResultSet.updateTime")
    override fun updateTimestamp(p0: String, p1: java.sql.Timestamp) = unsupported("ResultSet.updateTimestamp")
    override fun updateAsciiStream(p0: String, p1: java.io.InputStream, p2: Int) = unsupported("ResultSet.updateAsciiStream")
    override fun updateBinaryStream(p0: String, p1: java.io.InputStream, p2: Int) = unsupported("ResultSet.updateBinaryStream")
    override fun updateCharacterStream(p0: String, p1: java.io.Reader, p2: Int) = unsupported("ResultSet.updateCharacterStream")
    override fun updateObject(p0: String, p1: Any?, p2: Int) = unsupported("ResultSet.updateObject")
    override fun updateObject(p0: String, p1: Any?) = unsupported("ResultSet.updateObject")
    override fun insertRow() = unsupported("ResultSet.insertRow")
    override fun updateRow() = unsupported("ResultSet.updateRow")
    override fun deleteRow() = unsupported("ResultSet.deleteRow")
    override fun refreshRow() = unsupported("ResultSet.refreshRow")
    override fun cancelRowUpdates() = unsupported("ResultSet.cancelRowUpdates")
    override fun moveToInsertRow() = unsupported("ResultSet.moveToInsertRow")
    override fun moveToCurrentRow() = unsupported("ResultSet.moveToCurrentRow")
    override fun getStatement(): java.sql.Statement = unsupported("ResultSet.getStatement")
    override fun getRef(p0: Int): java.sql.Ref = unsupported("ResultSet.getRef")
    override fun getBlob(p0: Int): java.sql.Blob = unsupported("ResultSet.getBlob")
    override fun getClob(p0: Int): java.sql.Clob = unsupported("ResultSet.getClob")
    override fun getArray(p0: Int): java.sql.Array = unsupported("ResultSet.getArray")
    override fun getRef(p0: String): java.sql.Ref = unsupported("ResultSet.getRef")
    override fun getBlob(p0: String): java.sql.Blob = unsupported("ResultSet.getBlob")
    override fun getClob(p0: String): java.sql.Clob = unsupported("ResultSet.getClob")
    override fun getArray(p0: String): java.sql.Array = unsupported("ResultSet.getArray")
    override fun getDate(p0: Int, p1: java.util.Calendar): java.sql.Date = unsupported("ResultSet.getDate")
    override fun getDate(p0: String, p1: java.util.Calendar): java.sql.Date = unsupported("ResultSet.getDate")
    override fun getTime(p0: Int, p1: java.util.Calendar): java.sql.Time = unsupported("ResultSet.getTime")
    override fun getTime(p0: String, p1: java.util.Calendar): java.sql.Time = unsupported("ResultSet.getTime")
    override fun getTimestamp(p0: Int, p1: java.util.Calendar): java.sql.Timestamp = unsupported("ResultSet.getTimestamp")
    override fun getTimestamp(p0: String, p1: java.util.Calendar): java.sql.Timestamp = unsupported("ResultSet.getTimestamp")
    override fun getURL(p0: Int): java.net.URL = unsupported("ResultSet.getURL")
    override fun getURL(p0: String): java.net.URL = unsupported("ResultSet.getURL")
    override fun updateRef(p0: Int, p1: java.sql.Ref) = unsupported("ResultSet.updateRef")
    override fun updateRef(p0: String, p1: java.sql.Ref) = unsupported("ResultSet.updateRef")
    override fun updateBlob(p0: Int, p1: java.sql.Blob) = unsupported("ResultSet.updateBlob")
    override fun updateBlob(p0: String, p1: java.sql.Blob) = unsupported("ResultSet.updateBlob")
    override fun updateClob(p0: Int, p1: java.sql.Clob) = unsupported("ResultSet.updateClob")
    override fun updateClob(p0: String, p1: java.sql.Clob) = unsupported("ResultSet.updateClob")
    override fun updateArray(p0: Int, p1: java.sql.Array) = unsupported("ResultSet.updateArray")
    override fun updateArray(p0: String, p1: java.sql.Array) = unsupported("ResultSet.updateArray")
    override fun getRowId(p0: Int): java.sql.RowId = unsupported("ResultSet.getRowId")
    override fun getRowId(p0: String): java.sql.RowId = unsupported("ResultSet.getRowId")
    override fun updateRowId(p0: Int, p1: java.sql.RowId) = unsupported("ResultSet.updateRowId")
    override fun updateRowId(p0: String, p1: java.sql.RowId) = unsupported("ResultSet.updateRowId")
    override fun updateNString(p0: Int, p1: String) = unsupported("ResultSet.updateNString")
    override fun updateNString(p0: String, p1: String) = unsupported("ResultSet.updateNString")
    override fun updateNClob(p0: Int, p1: java.sql.NClob) = unsupported("ResultSet.updateNClob")
    override fun updateNClob(p0: String, p1: java.sql.NClob) = unsupported("ResultSet.updateNClob")
    override fun getNClob(p0: Int): java.sql.NClob = unsupported("ResultSet.getNClob")
    override fun getNClob(p0: String): java.sql.NClob = unsupported("ResultSet.getNClob")
    override fun getSQLXML(p0: Int): java.sql.SQLXML = unsupported("ResultSet.getSQLXML")
    override fun getSQLXML(p0: String): java.sql.SQLXML = unsupported("ResultSet.getSQLXML")
    override fun updateSQLXML(p0: Int, p1: java.sql.SQLXML) = unsupported("ResultSet.updateSQLXML")
    override fun updateSQLXML(p0: String, p1: java.sql.SQLXML) = unsupported("ResultSet.updateSQLXML")
    override fun getNString(p0: Int): String = unsupported("ResultSet.getNString")
    override fun getNString(p0: String): String = unsupported("ResultSet.getNString")
    override fun getNCharacterStream(p0: Int): java.io.Reader = unsupported("ResultSet.getNCharacterStream")
    override fun getNCharacterStream(p0: String): java.io.Reader = unsupported("ResultSet.getNCharacterStream")
    override fun updateNCharacterStream(p0: Int, p1: java.io.Reader, p2: Long) = unsupported("ResultSet.updateNCharacterStream")
    override fun updateNCharacterStream(p0: String, p1: java.io.Reader, p2: Long) = unsupported("ResultSet.updateNCharacterStream")
    override fun updateAsciiStream(p0: Int, p1: java.io.InputStream, p2: Long) = unsupported("ResultSet.updateAsciiStream")
    override fun updateBinaryStream(p0: Int, p1: java.io.InputStream, p2: Long) = unsupported("ResultSet.updateBinaryStream")
    override fun updateCharacterStream(p0: Int, p1: java.io.Reader, p2: Long) = unsupported("ResultSet.updateCharacterStream")
    override fun updateAsciiStream(p0: String, p1: java.io.InputStream, p2: Long) = unsupported("ResultSet.updateAsciiStream")
    override fun updateBinaryStream(p0: String, p1: java.io.InputStream, p2: Long) = unsupported("ResultSet.updateBinaryStream")
    override fun updateCharacterStream(p0: String, p1: java.io.Reader, p2: Long) = unsupported("ResultSet.updateCharacterStream")
    override fun updateBlob(p0: Int, p1: java.io.InputStream, p2: Long) = unsupported("ResultSet.updateBlob")
    override fun updateBlob(p0: String, p1: java.io.InputStream, p2: Long) = unsupported("ResultSet.updateBlob")
    override fun updateClob(p0: Int, p1: java.io.Reader, p2: Long) = unsupported("ResultSet.updateClob")
    override fun updateClob(p0: String, p1: java.io.Reader, p2: Long) = unsupported("ResultSet.updateClob")
    override fun updateNClob(p0: Int, p1: java.io.Reader, p2: Long) = unsupported("ResultSet.updateNClob")
    override fun updateNClob(p0: String, p1: java.io.Reader, p2: Long) = unsupported("ResultSet.updateNClob")
    override fun updateNCharacterStream(p0: Int, p1: java.io.Reader) = unsupported("ResultSet.updateNCharacterStream")
    override fun updateNCharacterStream(p0: String, p1: java.io.Reader) = unsupported("ResultSet.updateNCharacterStream")
    override fun updateAsciiStream(p0: Int, p1: java.io.InputStream) = unsupported("ResultSet.updateAsciiStream")
    override fun updateBinaryStream(p0: Int, p1: java.io.InputStream) = unsupported("ResultSet.updateBinaryStream")
    override fun updateCharacterStream(p0: Int, p1: java.io.Reader) = unsupported("ResultSet.updateCharacterStream")
    override fun updateAsciiStream(p0: String, p1: java.io.InputStream) = unsupported("ResultSet.updateAsciiStream")
    override fun updateBinaryStream(p0: String, p1: java.io.InputStream) = unsupported("ResultSet.updateBinaryStream")
    override fun updateCharacterStream(p0: String, p1: java.io.Reader) = unsupported("ResultSet.updateCharacterStream")
    override fun updateBlob(p0: Int, p1: java.io.InputStream) = unsupported("ResultSet.updateBlob")
    override fun updateBlob(p0: String, p1: java.io.InputStream) = unsupported("ResultSet.updateBlob")
    override fun updateClob(p0: Int, p1: java.io.Reader) = unsupported("ResultSet.updateClob")
    override fun updateClob(p0: String, p1: java.io.Reader) = unsupported("ResultSet.updateClob")
    override fun updateNClob(p0: Int, p1: java.io.Reader) = unsupported("ResultSet.updateNClob")
    override fun updateNClob(p0: String, p1: java.io.Reader) = unsupported("ResultSet.updateNClob")

}

// ── ResultSetMetaData ──

private class FrameworkResultSetMetaData(private val cursor: Cursor) : java.sql.ResultSetMetaData {
    override fun isWrapperFor(p0: Class<*>): Boolean = unsupported("ResultSetMetaData.isWrapperFor")

    override fun getColumnCount(): Int = cursor.columnCount
    override fun getColumnLabel(column: Int): String = cursor.getColumnName(column - 1)
    override fun getColumnName(column: Int): String = cursor.getColumnName(column - 1)
    override fun isAutoIncrement(column: Int): Boolean = false
    override fun isCaseSensitive(column: Int): Boolean = false
    override fun isSearchable(column: Int): Boolean = true
    override fun isCurrency(column: Int): Boolean = false
    override fun isNullable(column: Int): Int = java.sql.ResultSetMetaData.columnNullableUnknown
    override fun isSigned(column: Int): Boolean = false
    override fun isReadOnly(column: Int): Boolean = true
    override fun isWritable(column: Int): Boolean = false
    override fun isDefinitelyWritable(column: Int): Boolean = false
    override fun getTableName(column: Int): String = ""
    override fun getSchemaName(column: Int): String = ""
    override fun getCatalogName(column: Int): String = ""

    override fun getColumnDisplaySize(p0: Int): Int = unsupported("ResultSetMetaData.getColumnDisplaySize")
    override fun getPrecision(p0: Int): Int = unsupported("ResultSetMetaData.getPrecision")
    override fun getScale(p0: Int): Int = unsupported("ResultSetMetaData.getScale")
    override fun getColumnType(p0: Int): Int = unsupported("ResultSetMetaData.getColumnType")
    override fun getColumnTypeName(p0: Int): String = unsupported("ResultSetMetaData.getColumnTypeName")
    override fun getColumnClassName(p0: Int): String = unsupported("ResultSetMetaData.getColumnClassName")
    override fun <T : Any?> unwrap(p0: Class<T>): T = unsupported("ResultSetMetaData.unwrap")

}

// ── 绑定值序列化（rawQuery String[] 通道与 SQLiteStatement 通道共用） ──

private fun bindArgString(v: Any?): String? = when (v) {
    null -> null
    is String -> v
    is Long -> v.toString()
    is Int -> v.toString()
    is Double -> v.toString()
    is Boolean -> if (v) "1" else "0"
    is ByteArray -> throw java.sql.SQLException("rawQuery 通道不接受 blob 形参")
    else -> throw java.sql.SQLException("不支持的绑定类型: ${v::class.java.name}")
}

private fun bindTo(st: SQLiteStatement, index: Int, v: Any?) = when (v) {
    null -> st.bindNull(index)
    is String -> st.bindString(index, v)
    is Long -> st.bindLong(index, v)
    is Int -> st.bindLong(index, v.toLong())
    is Double -> st.bindDouble(index, v)
    is Boolean -> st.bindLong(index, if (v) 1L else 0L)
    is ByteArray -> st.bindBlob(index, v)
    else -> throw java.sql.SQLException("不支持的绑定类型: ${v::class.java.name}")
}
