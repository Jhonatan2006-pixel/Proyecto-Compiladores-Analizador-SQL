import java_cup.runtime.Symbol;
%%
%class Lexer
%unicode
%cup
%line
%column
%ignorecase

%{
    private Symbol symbol(int type) { return new Symbol(type, yyline + 1, yycolumn + 1); }
    private Symbol symbol(int type, Object value) { return new Symbol(type, yyline + 1, yycolumn + 1, value); }
%}

WHITE = [ \t\r\n\f]+
ID = [a-zA-Z_#][a-zA-Z0-9_#$]*
BRACKET_ID = \[[^\]]+\]
INTNUM = [0-9]+
DECNUM = [0-9]+\.[0-9]+
STRING = \'([^\'\\]|\\.|\'\')*\'|\"([^\"\\]|\\.)*\"
LINE_COMMENT = "--".*
BLOCK_COMMENT = "/\\*"([^*]|\\*+[^*/])*"\\*"+"/"

%%
{WHITE}             { }
{LINE_COMMENT}      { }
{BLOCK_COMMENT}     { }

"create"            { return symbol(sym.CREATE); }
"database"          { return symbol(sym.DATABASE); }
"table"             { return symbol(sym.TABLE); }
"select"            { return symbol(sym.SELECT); }
"from"              { return symbol(sym.FROM); }
"where"             { return symbol(sym.WHERE); }
"update"            { return symbol(sym.UPDATE); }
"set"               { return symbol(sym.SET); }
"insert"            { return symbol(sym.INSERT); }
"into"              { return symbol(sym.INTO); }
"values"            { return symbol(sym.VALUES); }
"join"              { return symbol(sym.JOIN); }
"on"                { return symbol(sym.ON); }
"as"                { return symbol(sym.AS); }
"and"               { return symbol(sym.AND); }
"or"                { return symbol(sym.OR); }
"left"              { return symbol(sym.LEFT); }
"right"             { return symbol(sym.RIGHT); }
"full"              { return symbol(sym.FULL); }
"inner"             { return symbol(sym.INNER); }
"outer"             { return symbol(sym.OUTER); }
"delete"            { return symbol(sym.DELETE); }
"use"               { return symbol(sym.USE); }
"drop"              { return symbol(sym.DROP); }
"alter"             { return symbol(sym.ALTER); }
"primary"           { return symbol(sym.PRIMARY); }
"key"               { return symbol(sym.KEY); }
"not"               { return symbol(sym.NOT); }
"null"              { return symbol(sym.NULL); }
"identity"          { return symbol(sym.IDENTITY); }
"order"             { return symbol(sym.ORDER); }
"by"                { return symbol(sym.BY); }
"group"             { return symbol(sym.GROUP); }
"having"            { return symbol(sym.HAVING); }
"top"               { return symbol(sym.TOP); }
"distinct"          { return symbol(sym.DISTINCT); }

"int"               { return symbol(sym.INT_TYPE); }
"varchar"           { return symbol(sym.VARCHAR_TYPE); }
"nvarchar"          { return symbol(sym.VARCHAR_TYPE); }
"char"              { return symbol(sym.VARCHAR_TYPE); }
"datetime"          { return symbol(sym.DATETIME_TYPE); }
"date"              { return symbol(sym.DATETIME_TYPE); }
"decimal"           { return symbol(sym.DECIMAL_TYPE); }
"numeric"           { return symbol(sym.DECIMAL_TYPE); }
"float"             { return symbol(sym.DECIMAL_TYPE); }
"conteo"            { return symbol(sym.CONTEO); }
"count"             { return symbol(sym.CONTEO); }
"sum"               { return symbol(sym.CONTEO); }
"avg"               { return symbol(sym.CONTEO); }

"("                 { return symbol(sym.LPAREN); }
")"                 { return symbol(sym.RPAREN); }
","                 { return symbol(sym.COMMA); }
";"                 { return symbol(sym.SEMI); }
"."                 { return symbol(sym.DOT); }
"*"                 { return symbol(sym.STAR); }
"="                 { return symbol(sym.ASSIGN); }
">="|"<="|"<>"|"!="|">"|"<"|"+"|"-"|"/" { return symbol(sym.OP); }

{DECNUM}            { return symbol(sym.DECIMAL_LITERAL, yytext()); }
{INTNUM}            { return symbol(sym.NUMBER, yytext()); }
{STRING}            { return symbol(sym.STRING_LITERAL, yytext()); }
{BRACKET_ID}        { return symbol(sym.IDENT, yytext()); }
{ID}                { return symbol(sym.IDENT, yytext()); }

. { throw new RuntimeException("Error léxico: símbolo inválido '" + yytext() + "' en línea " + (yyline + 1) + ", columna " + (yycolumn + 1)); }

<<EOF>>             { return symbol(sym.EOF); }
