package admin

import io.r2dbc.spi.Connection
import io.r2dbc.spi.ConnectionFactories
import io.r2dbc.spi.ConnectionFactory
import io.r2dbc.spi.Row
import io.r2dbc.spi.Statement
import kotlinx.coroutines.reactive.asFlow
import kotlinx.coroutines.reactive.awaitFirstOrNull
import kotlinx.coroutines.reactive.awaitSingle
import java.time.LocalDate
import java.time.OffsetDateTime

/**
 * Small SQL helper on top of R2DBC, for the admin panel only.
 * The admin queries are mostly counts and joins over several tables, easier to read as plain SQL.
 * Every value goes through bind parameters ($1, $2...), never through string building.
 */

class Sql(private val factory: ConnectionFactory) {

    suspend fun <T : Any> query(sql: String, vararg params: Any, mapper: (Row) -> T): List<T> = withConnection { connection ->
        val statement = connection.createStatement(sql).bindAll(params)
        val rows = mutableListOf<T>()
        // One result per statement: its rows are read before the next result, like flatMapConcat
        statement.execute().asFlow().collect { result ->
            result.map { row, _ -> mapper(row) }.asFlow().collect { rows += it }
        }
        rows
    }

    suspend fun <T : Any> queryOne(sql: String, vararg params: Any, mapper: (Row) -> T): T? =
        query(sql, *params, mapper = mapper).firstOrNull()

    /** Runs an INSERT, UPDATE, DELETE or DDL statement and returns the number of changed rows */
    suspend fun execute(sql: String, vararg params: Any): Long = withConnection { connection ->
        val statement = connection.createStatement(sql).bindAll(params)
        var changed = 0L
        statement.execute().asFlow().collect { result ->
            changed += result.rowsUpdated.awaitFirstOrNull() ?: 0L
        }
        changed
    }

    private fun Statement.bindAll(params: Array<out Any>): Statement {
        params.forEachIndexed { index, value -> bind(index, value) }
        return this
    }

    private suspend fun <T> withConnection(block: suspend (Connection) -> T): T {
        val connection = factory.create().awaitSingle()
        try {
            return block(connection)
        } finally {
            connection.close().awaitFirstOrNull()
        }
    }

    companion object {
        /** urlWithCredentials looks like r2dbc:postgresql://user:password@host:5432/bloomit */
        fun connect(urlWithCredentials: String) = Sql(ConnectionFactories.get(urlWithCredentials))
    }
}

// Typed column readers (PostgreSQL types: bigint, integer, text, boolean, timestamptz, date, double precision)
fun Row.long(name: String): Long = get(name, Long::class.javaObjectType) ?: 0L
fun Row.longOrNull(name: String): Long? = get(name, Long::class.javaObjectType)
fun Row.int(name: String): Int = get(name, Int::class.javaObjectType) ?: 0
fun Row.double(name: String): Double = get(name, Double::class.javaObjectType) ?: 0.0
fun Row.str(name: String): String? = get(name, String::class.java)
fun Row.bool(name: String): Boolean = get(name, Boolean::class.javaObjectType) ?: false
fun Row.time(name: String): OffsetDateTime? = get(name, OffsetDateTime::class.java)
fun Row.date(name: String): LocalDate? = get(name, LocalDate::class.java)
