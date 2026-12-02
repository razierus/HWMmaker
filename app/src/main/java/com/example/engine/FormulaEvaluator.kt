package com.example.engine

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.round

/**
 * Вычислитель формул для столбцов типа COMPUTED (`f(x)`) и расчётных полей форм.
 * Поддерживает арифметику, сравнения, конкатенацию (`||`) и функции:
 * `ROUND`, `ABS`, `MIN`, `MAX`, `SUM`, `UPPER`, `LOWER`, `TRIM`, `LEN`, `CONCAT`,
 * `COALESCE`, `IF`, `NOW`, `DATE`, `UUID`.
 */
object FormulaEvaluator {

  private val fieldRefRegex = Regex("\\{([a-zA-Z0-9_а-яА-ЯёЁ ]+)\\}")

  /** Вычисляет значение формулы в контексте конкретной строки таблицы (`row`). */
  fun evaluate(formula: String, row: Map<String, String>): String {
    val trimmed = formula.trim()
    if (trimmed.isEmpty()) return ""
    return try {
      val value = Parser(trimmed, row).parseExpression()
      formatValue(value)
    } catch (e: Exception) {
      "#ERR: ${e.message ?: "syntax"}"
    }
  }

  /** Возвращает список имён полей, на которые ссылается формула через `{имя_поля}`. */
  fun extractDependencies(formula: String): List<String> =
    fieldRefRegex.findAll(formula).map { it.groupValues[1].trim() }.distinct().toList()

  private fun formatValue(value: Any?): String = when (value) {
    null -> ""
    is Boolean -> if (value) "true" else "false"
    is Double -> {
      if (value.isNaN() || value.isInfinite()) "0"
      else if (value % 1.0 == 0.0 && abs(value) < 1e12) value.toLong().toString()
      else String.format(Locale.US, "%.4f", value).trimEnd('0').trimEnd('.')
    }
    else -> value.toString()
  }

  private sealed interface Token {
    data class Num(val value: Double) : Token
    data class Str(val value: String) : Token
    data class Ident(val name: String) : Token
    data class Field(val name: String) : Token
    data class Op(val symbol: String) : Token
    data object LParen : Token
    data object RParen : Token
    data object Comma : Token
  }

  private fun tokenize(input: String): List<Token> {
    val tokens = mutableListOf<Token>()
    var i = 0
    while (i < input.length) {
      val ch = input[i]
      when {
        ch.isWhitespace() -> i++
        ch == '(' -> { tokens.add(Token.LParen); i++ }
        ch == ')' -> { tokens.add(Token.RParen); i++ }
        ch == ',' -> { tokens.add(Token.Comma); i++ }
        ch == '{' -> {
          val close = input.indexOf('}', i + 1)
          require(close > i) { "Unclosed '{'" }
          tokens.add(Token.Field(input.substring(i + 1, close).trim()))
          i = close + 1
        }
        ch == '\'' || ch == '"' -> {
          val quote = ch
          val sb = StringBuilder()
          i++
          while (i < input.length && input[i] != quote) {
            if (input[i] == '\\' && i + 1 < input.length) {
              sb.append(input[i + 1])
              i += 2
            } else {
              sb.append(input[i])
              i++
            }
          }
          require(i < input.length) { "Unclosed string" }
          tokens.add(Token.Str(sb.toString()))
          i++
        }
        ch == '|' && i + 1 < input.length && input[i + 1] == '|' -> {
          tokens.add(Token.Op("||")); i += 2
        }
        ch == '!' && i + 1 < input.length && input[i + 1] == '=' -> {
          tokens.add(Token.Op("!=")); i += 2
        }
        ch == '<' && i + 1 < input.length && input[i + 1] == '=' -> {
          tokens.add(Token.Op("<=")); i += 2
        }
        ch == '>' && i + 1 < input.length && input[i + 1] == '=' -> {
          tokens.add(Token.Op(">=")); i += 2
        }
        ch in listOf('+', '-', '*', '/', '%', '=', '<', '>') -> {
          tokens.add(Token.Op(ch.toString())); i++
        }
        ch.isDigit() || (ch == '.' && i + 1 < input.length && input[i + 1].isDigit()) -> {
          val start = i
          while (i < input.length && (input[i].isDigit() || input[i] == '.')) i++
          val num = input.substring(start, i).toDoubleOrNull()
            ?: throw IllegalArgumentException("Bad number")
          tokens.add(Token.Num(num))
        }
        ch.isLetter() || ch == '_' -> {
          val start = i
          while (i < input.length && (input[i].isLetterOrDigit() || input[i] == '_')) i++
          tokens.add(Token.Ident(input.substring(start, i)))
        }
        else -> throw IllegalArgumentException("Unexpected '$ch'")
      }
    }
    return tokens
  }

  private class Parser(input: String, private val row: Map<String, String>) {
    private val tokens = tokenize(input)
    private var pos = 0

    private fun peek(): Token? = tokens.getOrNull(pos)
    private fun next(): Token = tokens[pos++]

    fun parseExpression(): Any? = parseComparison()

    private fun parseComparison(): Any? {
      var left = parseConcat()
      while (true) {
        val op = (peek() as? Token.Op)?.symbol
        if (op in listOf("=", "!=", "<", ">", "<=", ">=")) {
          next()
          val right = parseConcat()
          left = compareValues(left, right, op!!)
        } else break
      }
      return left
    }

    private fun parseConcat(): Any? {
      var left = parseAdditive()
      while ((peek() as? Token.Op)?.symbol == "||") {
        next()
        val right = parseAdditive()
        left = formatValue(left) + formatValue(right)
      }
      return left
    }

    private fun parseAdditive(): Any? {
      var left = parseMultiplicative()
      while (true) {
        val op = (peek() as? Token.Op)?.symbol
        if (op == "+" || op == "-") {
          next()
          val right = parseMultiplicative()
          val l = toDouble(left)
          val r = toDouble(right)
          left = if (op == "+") l + r else l - r
        } else break
      }
      return left
    }

    private fun parseMultiplicative(): Any? {
      var left = parseUnary()
      while (true) {
        val op = (peek() as? Token.Op)?.symbol
        if (op == "*" || op == "/" || op == "%") {
          next()
          val right = parseUnary()
          val l = toDouble(left)
          val r = toDouble(right)
          left = when (op) {
            "*" -> l * r
            "/" -> if (r == 0.0) 0.0 else l / r
            else -> if (r == 0.0) 0.0 else l % r
          }
        } else break
      }
      return left
    }

    private fun parseUnary(): Any? {
      val op = (peek() as? Token.Op)?.symbol
      if (op == "-") {
        next()
        return -toDouble(parseUnary())
      }
      if (op == "+") {
        next()
        return toDouble(parseUnary())
      }
      return parsePrimary()
    }

    private fun parsePrimary(): Any? {
      return when (val t = next()) {
        is Token.Num -> t.value
        is Token.Str -> t.value
        is Token.Field -> {
          val raw = row.entries.firstOrNull { it.key.equals(t.name, ignoreCase = true) }?.value ?: ""
          raw.toDoubleOrNull() ?: raw
        }
        is Token.Ident -> {
          if (peek() == Token.LParen) {
            next() // consume '('
            val args = mutableListOf<Any?>()
            if (peek() != Token.RParen) {
              args.add(parseExpression())
              while (peek() == Token.Comma) {
                next()
                args.add(parseExpression())
              }
            }
            require(peek() == Token.RParen) { "Missing ')'" }
            next()
            callFunction(t.name.uppercase(Locale.ROOT), args)
          } else {
            when (t.name.uppercase(Locale.ROOT)) {
              "TRUE" -> true
              "FALSE" -> false
              "NULL" -> ""
              else -> {
                val raw = row.entries.firstOrNull { it.key.equals(t.name, ignoreCase = true) }?.value
                if (raw != null) raw.toDoubleOrNull() ?: raw else t.name
              }
            }
          }
        }
        Token.LParen -> {
          val expr = parseExpression()
          require(peek() == Token.RParen) { "Missing ')'" }
          next()
          expr
        }
        else -> throw IllegalArgumentException("Unexpected token $t")
      }
    }

    private fun callFunction(name: String, args: List<Any?>): Any? = when (name) {
      "ROUND" -> {
        val v = toDouble(args.getOrNull(0))
        val digits = toDouble(args.getOrNull(1)).toInt().coerceIn(0, 8)
        var factor = 1.0
        repeat(digits) { factor *= 10.0 }
        round(v * factor) / factor
      }
      "ABS" -> abs(toDouble(args.getOrNull(0)))
      "MIN" -> args.minOfOrNull { toDouble(it) } ?: 0.0
      "MAX" -> args.maxOfOrNull { toDouble(it) } ?: 0.0
      "SUM" -> args.sumOf { toDouble(it) }
      "UPPER" -> formatValue(args.getOrNull(0)).uppercase(Locale.getDefault())
      "LOWER" -> formatValue(args.getOrNull(0)).lowercase(Locale.getDefault())
      "TRIM" -> formatValue(args.getOrNull(0)).trim()
      "LEN" -> formatValue(args.getOrNull(0)).length.toDouble()
      "CONCAT" -> args.joinToString("") { formatValue(it) }
      "COALESCE" -> args.firstOrNull { formatValue(it).isNotBlank() } ?: ""
      "IF" -> {
        val cond = toBoolean(args.getOrNull(0))
        if (cond) args.getOrNull(1) else args.getOrNull(2)
      }
      "NOW" -> SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
      "DATE" -> SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
      "UUID" -> UUID.randomUUID().toString()
      else -> throw IllegalArgumentException("Unknown fn $name")
    }

    private fun toDouble(v: Any?): Double = when (v) {
      is Double -> v
      is Number -> v.toDouble()
      is Boolean -> if (v) 1.0 else 0.0
      is String -> v.trim().replace(',', '.').toDoubleOrNull() ?: 0.0
      else -> 0.0
    }

    private fun toBoolean(v: Any?): Boolean = when (v) {
      is Boolean -> v
      is Double -> v != 0.0
      is String -> v.equals("true", ignoreCase = true) || v == "1" || (v.toDoubleOrNull()?.let { it != 0.0 } == true)
      else -> false
    }

    private fun compareValues(left: Any?, right: Any?, op: String): Boolean {
      val lNum = left as? Double ?: (left as? String)?.toDoubleOrNull()
      val rNum = right as? Double ?: (right as? String)?.toDoubleOrNull()
      val cmp = if (lNum != null && rNum != null) {
        lNum.compareTo(rNum)
      } else {
        formatValue(left).compareTo(formatValue(right), ignoreCase = true)
      }
      return when (op) {
        "=" -> cmp == 0
        "!=" -> cmp != 0
        "<" -> cmp < 0
        ">" -> cmp > 0
        "<=" -> cmp <= 0
        ">=" -> cmp >= 0
        else -> false
      }
    }
  }
}
