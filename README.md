# CorePlus Client

CorePlus的前端软件，使用Composable开发。提供登录到后端、从后端拉取课表和成绩并缓存在本地显示等功能。

## 构建需求

需要参考[local.properties.example](local.properties.example)在[local.properties](local.properties)中添加以下字段

```
# 后端URL
coreplus.api.base_url=……

# 教务系统直连地址
school.api.base_url=……
school.api.path.captcha=……
school.api.path.login=……
school.api.path.schedule=……
school.api.login.method=……
```

其中教务系统直连地址只有`从教务系统获取课表`来源需要。若不需要提供此功能，可以不提供相应的api。

## 课表获取

软件提供了三个获取课表的数据源。

- 从教务系统获取：直接请求并解析教务系统的响应。
- 从中转站获取：通过CorePlus后端代理登录和请求教务系统。
- 从公共课表缓存池获取：通过CorePlus后端获取别人请求成功的课表。

> 直接从教务系统获取课表是开发过程中，后端没有完成时的临时处理方案。该功能现已不再维护，建议让后端提供相应服务。

## 课表显示

在成功获取课标后，会经历以下处理：

- 课表缓存：将课表缓存到本地，方便下次启动时读取
- 课标解析：将课表Json解析为领域对象
- 周数解析：在周次选择页面中添加与课表周数相同的周次选择按钮
- 日期解析：自动推断开学日期，定位当前周数并计算星期对应日期
- 标签处理：分组实例化课表标签，例如分组信息和错峰下课提醒
- 布局绘制：根据设置（表格和列表）在屏幕上绘制表格并确定各个课程块的位置
- 内容填充：将课程块和空白块填充进表格并处理连课显示
- 标签添加：在绘制好的课程块上测量、调整、裁切和丢弃课程标签

上述处理不严格按照顺序进行，部分处理是并行或并发处理。

## 相关设置

在`更多设置`中可以调整以下设置：

- 显示周末：在绘制课程表格时是否绘制周末两天
- 保存凭据：是否将账号和密码加密存储在本地
- 显示模式：可选浅色/深色/跟随系统设置
- 背景设置：可选纯色与图片背景。图片背景可设置背景浓度。

## 错峰下课提醒

部分学校有错峰下课安排，且典型行为是按照楼栋决定是否延迟15分钟将下课人流错开。

软件内已内置一套示例错峰下课楼栋列表。当第二大节课的上课位置位于该列表内时将会在课程块中添加错峰提醒标签。

在右上角展开菜单中勾选显示错峰时间时，左侧时间轴的第二大节课的上下课时间将替换为延迟15分钟后的时间并标注为提醒色。

## 截图展示

### 纯色背景
| 表格视图 | 列表视图 | 下拉菜单 |
| :-------- | :-------- | :-------- |
|![截图1](./images/schedule_table_solid_color.jpg)|![截图2](./images/schedule_list_solid_color.jpg)|![截图3](./images/over_menu_solid_color.jpg)|

### 图片背景
| 表格视图 | 列表视图 | 下拉菜单 |
| :-------- | :-------- | :-------- |
|![截图4](./images/schedule_table_image_background.jpg)|![截图5](./images/schedule_list_image_background.jpg)|![截图6](./images/over_menu_image_background.jpg)|

### 功能界面
| 登录 | 成绩 | 选课源 |
| :-------- | :-------- | :-------- |
|![截图7](./images/login.jpg)|![截图8](./images/grades.jpg)|![截图9](./images/fetch_source_selctor.jpg)|

### 其他页面
| 更多设置 | 公共课表池 | 周选择器 |
| :-------- | :-------- | :-------- |
|![截图10](./images/more_settings.jpg)|![截图11](./images/pulic_schedule_pool.jpg)|![截图12](./images/week_selector.jpg)|