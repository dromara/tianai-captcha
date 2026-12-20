import ImageClick from "../image_click/image_click"
/**
 * 图标点选
 */
const TYPE = "ICON_CLICK"
class IconClick extends ImageClick {
    constructor(divId, styleConfig) {
        super(divId, styleConfig);
        this.type = TYPE;
    }
}

export default IconClick;
