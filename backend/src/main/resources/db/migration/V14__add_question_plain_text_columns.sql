-- 为知识条目增加纯文本检索列与 ngram 全文索引，隔离 HTML/CSS/JS 噪声并加速搜索召回
ALTER TABLE knowledge_question
    ADD COLUMN question_plain_text TEXT NULL COMMENT '题干纯文本，用于搜索匹配与标题相关性排序' AFTER question_text,
    ADD COLUMN summary_plain_text TEXT NULL COMMENT '摘要纯文本，用于搜索匹配与结果预览' AFTER summary,
    ADD COLUMN answer_plain_text MEDIUMTEXT NULL COMMENT '正文纯文本，用于搜索匹配与摘要窗口截取' AFTER answer_text,
    ADD FULLTEXT INDEX ft_question_plain (question_plain_text, summary_plain_text, answer_plain_text) WITH PARSER ngram;
