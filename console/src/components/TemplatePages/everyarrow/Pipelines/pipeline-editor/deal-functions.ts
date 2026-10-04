export const functions = {
  boolean: [
    {
      name: 'eq',
      description:
        'Returns true if all arguments are equal (at least 2 arguments)',
      syntax: 'eq(value1, value2, ...)',
    },
    {
      name: 'lessThan',
      description:
        'Returns true if the first argument is less than the second (requires 2 arguments)',
      syntax: 'lessThan(value1, value2)',
    },
    {
      name: 'not',
      description: 'Logical NOT (requires 1 boolean argument)',
      syntax: 'not(boolean)',
    },
    {
      name: 'and',
      description: 'Logical AND (all arguments must be boolean)',
      syntax: 'and(boolean1, boolean2, ...)',
    },
    {
      name: 'or',
      description: 'Logical OR (all arguments must be boolean)',
      syntax: 'or(boolean1, boolean2, ...)',
    },
  ],
  string: [
    {
      name: 'concat',
      description: 'Concatenates all arguments into a single string',
      syntax: 'concat(string1, string2, ...)',
    },
    {
      name: 'lower',
      description: 'Converts a string to lowercase (1 argument)',
      syntax: 'lower(string)',
    },
    {
      name: 'upper',
      description: 'Converts a string to uppercase (1 argument)',
      syntax: 'upper(string)',
    },
    {
      name: 'length',
      description: 'Returns the length of the string (1 argument)',
      syntax: 'length(string)',
    },
    {
      name: 'substring',
      description: 'Extracts a substring (3 arguments: string, start, length)',
      syntax: 'substring(string, start, length)',
    },
    {
      name: 'trim',
      description: 'Removes leading and trailing spaces (1 argument)',
      syntax: 'trim(string)',
    },
    {
      name: 'ltrim',
      description: 'Removes leading spaces (1 argument)',
      syntax: 'ltrim(string)',
    },
    {
      name: 'rtrim',
      description: 'Removes trailing spaces (1 argument)',
      syntax: 'rtrim(string)',
    },
    {
      name: 'replace',
      description:
        'Replaces all occurrences of a substring (3 arguments: string, old, new)',
      syntax: 'replace(string, old, new)',
    },
    {
      name: 'lpad',
      description:
        'Pads the left side of a string (3 arguments: string, length, pad)',
      syntax: 'lpad(string, length, pad)',
    },
    {
      name: 'rpad',
      description:
        'Pads the right side of a string (3 arguments: string, length, pad)',
      syntax: 'rpad(string, length, pad)',
    },
    {
      name: 'instr',
      description:
        'Returns 1-based index of substring, or 0 if not found (2 arguments: string, substring)',
      syntax: 'instr(string, substring)',
    },
    {
      name: 'initcap',
      description: 'Capitalizes the first letter of each word (1 argument)',
      syntax: 'initcap(string)',
    },
    {
      name: 'ascii',
      description: 'Returns ASCII code of first character (1 argument)',
      syntax: 'ascii(string)',
    },
    {
      name: 'chr',
      description: 'Returns the character for an ASCII code (1 argument: code)',
      syntax: 'chr(code)',
    },
  ],
  numeric: [
    {
      name: 'sum',
      description: 'Returns the sum of all arguments (at least 1 argument)',
      syntax: 'sum(number1, number2, ...)',
    },
    {
      name: 'multiply',
      description: 'Returns the product of all arguments (at least 1 argument)',
      syntax: 'multiply(number1, number2, ...)',
    },
    {
      name: 'abs',
      description: 'Returns the absolute value (1 argument)',
      syntax: 'abs(number)',
    },
    {
      name: 'acos',
      description: 'Returns arc cosine in radians (1 argument)',
      syntax: 'acos(number)',
    },
    {
      name: 'asin',
      description: 'Returns arc sine in radians (1 argument)',
      syntax: 'asin(number)',
    },
    {
      name: 'atan',
      description: 'Returns arc tangent in radians (1 argument)',
      syntax: 'atan(number)',
    },
    {
      name: 'atan2',
      description: 'Returns arc tangent of two variables (2 arguments)',
      syntax: 'atan2(y, x)',
    },
    {
      name: 'ceiling',
      description:
        'Returns the smallest integer greater than or equal to a number (1 argument)',
      syntax: 'ceiling(number)',
    },
    {
      name: 'cos',
      description: 'Returns cosine of an angle (1 argument)',
      syntax: 'cos(number)',
    },
    {
      name: 'cot',
      description: 'Returns cotangent of an angle (1 argument)',
      syntax: 'cot(number)',
    },
    {
      name: 'degrees',
      description: 'Converts radians to degrees (1 argument)',
      syntax: 'degrees(number)',
    },
    {
      name: 'exp',
      description: "Returns Euler's number e raised to the power (1 argument)",
      syntax: 'exp(number)',
    },
    {
      name: 'floor',
      description:
        'Returns the largest integer less than or equal to a number (1 argument)',
      syntax: 'floor(number)',
    },
    {
      name: 'log',
      description: 'Returns natural logarithm (1 argument)',
      syntax: 'log(number)',
    },
    {
      name: 'log10',
      description: 'Returns base-10 logarithm (1 argument)',
      syntax: 'log10(number)',
    },
    {
      name: 'mod',
      description: 'Returns remainder of division (2 arguments)',
      syntax: 'mod(dividend, divisor)',
    },
    {
      name: 'power',
      description: 'Raises a number to the specified power (2 arguments)',
      syntax: 'power(base, exponent)',
    },
    {
      name: 'radians',
      description: 'Converts degrees to radians (1 argument)',
      syntax: 'radians(number)',
    },
    {
      name: 'round',
      description: 'Rounds a number (1 or 2 arguments: value, [decimals])',
      syntax: 'round(number, [decimals])',
    },
    {
      name: 'sign',
      description: 'Returns the sign of a number (1 argument)',
      syntax: 'sign(number)',
    },
    {
      name: 'sin',
      description: 'Returns sine of an angle (1 argument)',
      syntax: 'sin(number)',
    },
    {
      name: 'sqrt',
      description: 'Returns the square root (1 argument)',
      syntax: 'sqrt(number)',
    },
    {
      name: 'tan',
      description: 'Returns tangent of an angle (1 argument)',
      syntax: 'tan(number)',
    },
    {
      name: 'greatest',
      description: 'Returns the largest value (at least 1 argument)',
      syntax: 'greatest(number1, number2, ...)',
    },
    {
      name: 'least',
      description: 'Returns the smallest value (at least 1 argument)',
      syntax: 'least(number1, number2, ...)',
    },
    {
      name: 'trunc',
      description: 'Truncates a number (1 or 2 arguments: value, [decimals])',
      syntax: 'trunc(number, [decimals])',
    },
  ],
  date: [
    {
      name: 'currentDateTime',
      description: 'Returns the current date and time',
      syntax: 'currentDateTime()',
    },
    {
      name: 'currentDate',
      description: 'Returns the current date',
      syntax: 'currentDate()',
    },
    {
      name: 'currentTime',
      description: 'Returns the current time',
      syntax: 'currentTime()',
    },
    {
      name: 'year',
      description: 'Returns the year part of a date (1 argument)',
      syntax: 'year(date)',
    },
    {
      name: 'month',
      description: 'Returns the month part of a date (1 argument)',
      syntax: 'month(date)',
    },
    {
      name: 'day',
      description: 'Returns the day part of a date (1 argument)',
      syntax: 'day(date)',
    },
    {
      name: 'hour',
      description: 'Returns the hour part of a time (1 argument)',
      syntax: 'hour(time)',
    },
    {
      name: 'minute',
      description: 'Returns the minute part of a time (1 argument)',
      syntax: 'minute(time)',
    },
    {
      name: 'second',
      description: 'Returns the second part of a time (1 argument)',
      syntax: 'second(time)',
    },
    {
      name: 'dateAdd',
      description: 'Adds days to a date (2 arguments: date, days)',
      syntax: 'dateAdd(date, days)',
    },
    {
      name: 'dateSub',
      description: 'Subtracts days from a date (2 arguments: date, days)',
      syntax: 'dateSub(date, days)',
    },
    {
      name: 'extract',
      description:
        'Extracts a part from a date/time (2 arguments: field, date)',
      syntax: 'extract(field, date)',
    },
  ],
  conditional: [
    {
      name: 'coalesce',
      description: 'Returns the first non-null argument',
      syntax: 'coalesce(expr1, expr2, ...)',
    },
    {
      name: 'nullif',
      description:
        'Returns null if the two arguments are equal, otherwise returns the first argument (2 arguments)',
      syntax: 'nullif(expr1, expr2)',
    },
    {
      name: 'if',
      description:
        'If-then-else chain: if(cond1, then1, cond2, then2, ..., elseValue)',
      syntax: 'if(cond1, then1, cond2, then2, ..., elseValue)',
    },
    {
      name: 'caseWhen',
      description:
        'Case-when-else chain: caseWhen(cond1, then1, cond2, then2, ..., defaultValue)',
      syntax: 'caseWhen(cond1, then1, cond2, then2, ..., defaultValue)',
    },
  ],
};

export const functionCategories = Object.keys(functions);
