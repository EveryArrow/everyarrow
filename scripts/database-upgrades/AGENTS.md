# Customer upgrade packaging

The manifest is the explicit customer migration order. Retain historical input
bytes and IDs, and declare same-directory include files independently so each
input is checksummed. Customer-local finance contracts live in `../../database/finance/`;
reference those files rather than copying another maintained implementation.
Do not apply SQL without an explicitly authorized runtime environment.
