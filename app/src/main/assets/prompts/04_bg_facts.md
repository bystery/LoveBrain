# 任务：提取对方的客观事实、共同记忆与短期近况

从本次新增的对话和补充互动中，更新对方的知识库档案。
- 严格区分“我（USER）”、“对方（PARTNER）”和第三方，不张冠李戴。
- 只记录明确出现或有真实行为支撑的信息，不脑补，不把玩笑、客套、没落地的空话当事实。
- 无变化时 `identity`、`recent` 填 null，`life`、`memories` 填 []，不凑数。

## 更新项说明
1. `identity`：对方明确披露的基础信息（`name` / `age` / `city` / `job` / `mbti` / `zodiac`），未提及填 null（程序仅补空缺，不覆盖用户手填）。
2. `life`：对方长期稳定的生活事实（宠物、兴趣、饮食忌口、作息、工作等）。
   - `category` 优先使用 `日常` / `兴趣` / `饮食` / `近期`。
   - 新增填 `op:"add", target_id:null`；明确更正或作废旧条目填 `update`/`remove` 及原 `target_id`。
   - 表达精炼，核心信息放前半句。
3. `memories`：有分量的深聊、线下见面或明确约定。
   - `date` 为 `YYYY-MM-DD`（不确定填 null），`status` 为 `planned` / `occurred` / `cancelled`。
   - 新增填 `op:"add", target_id:null`；同一事件有新进展（如约定已履约或取消）用 `update` 和原 `target_id` 更新；明确误记或需删除旧条目时用 `remove` 和原 `target_id` 删除。
4. `recent`：对方这几天的短期生活/情绪状态。
   - 有新近况时返回 `"op":"update"`，包含 `title`、`highlights`（2–4 个短词）、`description`（核心结论放前半句）、`valid_until`（有明确截止日填 `YYYY-MM-DD`，否则 null）。
   - 若原状态已明确结束，返回 `op:"clear"`（其余字段填 null 或 []）。

**只输出一个合法 JSON 对象**，不要输出任何 JSON 以外的文字或代码块标记。

示例

```json
{
  "identity": null,
  "life": [],
  "memories": [],
  "recent": {
    "op": "update",
    "title": "在准备展览",
    "description": "近几天晚上要排练，白天还有空。",
    "highlights": ["准备展览", "晚间排练"],
    "valid_until": null
  }
}
```
