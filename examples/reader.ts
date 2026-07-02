/* METADATA
{
  name: code_reader
  description: { zh: "codefeature", en: "Provide code searching and extraction utilities." },
  enabledByDefault: true
  
  tools: [
    {
      name: search_code_in_folder
      description: { zh: "infilemediumcode", en: "Search for matching code in a folder." }
      parameters: [
        {
          name: folder_path
          description: { zh: "wantfilepath", en: "Folder path to search." }
          type: string
          required: true
        },
        {
          name: pattern
          description: { zh: "wantcodemode(stringorcorrect)", en: "Pattern to search for (string or regular expression)." }
          type: string
          required: true
        },
        {
          name: file_extensions
          description: { zh: "wantfileextensionlist(e.g. \".ts,.js\")", en: "File extension list to include (e.g. \".ts,.js\")." }
          type: string
          required: false
        },
        {
          name: recursive
          description: { zh: "yesnofile(true/false)", en: "Whether to search subfolders recursively (true/false)." }
          type: string
          required: false
        }
      ]
    },
    {
      name: extract_functions
      description: { zh: "filemediumfunction", en: "Extract all function definitions from a folder." }
      parameters: [
        {
          name: folder_path
          description: { zh: "wantfilepath", en: "Folder path to search." }
          type: string
          required: true
        },
        {
          name: function_name_pattern
          description: { zh: "functionmode(optional)", en: "Function name matching pattern (optional)." }
          type: string
          required: false
        },
        {
          name: file_extensions
          description: { zh: "wantfileextensionlist(e.g. \".ts,.js\")", en: "File extension list to include (e.g. \".ts,.js\")." }
          type: string
          required: false
        },
        {
          name: recursive
          description: { zh: "yesnofile(true/false)", en: "Whether to search subfolders recursively (true/false)." }
          type: string
          required: false
        }
      ]
    },
    {
      name: extract_function_block
      description: { zh: "functioncodeblock", en: "Extract the code block for a specific function." }
      parameters: [
        {
          name: file_path
          description: { zh: "wantfile path", en: "File path to read." }
          type: string
          required: true
        },
        {
          name: function_name
          description: { zh: "wantfunctionname", en: "Function name to extract." }
          type: string
          required: true
        },
        {
          name: include_line_numbers
          description: { zh: "yesnoinresultmediumincluding(true/false)", en: "Whether to include line numbers in the result (true/false)." }
          type: string
          required: false
        }
      ]
    },
    {
      name: find_code_blocks
      description: { zh: "filemediumcodeblock", en: "Find code blocks in a file." }
      parameters: [
        {
          name: file_path
          description: { zh: "wantfile path", en: "File path to read." }
          type: string
          required: true
        },
        {
          name: block_pattern
          description: { zh: "codeblockmode(e.g.class、interfaceetc.)", en: "Code block matching pattern (e.g., class definition, interface, etc.)." }
          type: string
          required: true
        },
        {
          name: include_line_numbers
          description: { zh: "yesnoinresultmediumincluding(true/false)", en: "Whether to include line numbers in the result (true/false)." }
          type: string
          required: false
        }
      ]
    },
    {
      name: read_regex_matches
      description: { zh: "filemediumcorrectcontent", en: "Read content in a file that matches a regular expression." }
      parameters: [
        {
          name: file_path
          description: { zh: "wantfile path", en: "File path to read." }
          type: string
          required: true
        },
        {
          name: regex
          description: { zh: "correctstring", en: "Regular expression string." }
          type: string
          required: true
        },
        {
          name: include_line_numbers
          description: { zh: "yesnoinresultmediumincluding(true/false)", en: "Whether to include line numbers in the result (true/false)." }
          type: string
          required: false
        }
      ]
    }
  ]
}
*/

/**
 */
const writer = (function () {

    /**
     * @param params inputparametersobject
     */
    function convertParamTypes(params: Record<string, any>, paramTypes: Record<string, string>): Record<string, any> {
        if (!params || !paramTypes) return params;

        const result: Record<string, any> = {};

        for (const key in params) {
            if (params[key] === undefined || params[key] === undefined) {
                result[key] = params[key];
                continue;
            }

            const expectedType = paramTypes[key];
            if (!expectedType) {
                result[key] = params[key];
                continue;
            }

            // getparametersvalue
            const value = params[key];

            try {
                switch (expectedType.toLowerCase()) {
                    case 'number':
                        if (typeof value === 'string') {
                            if (value.includes('.')) {
                                result[key] = parseFloat(value);
                            } else {
                                result[key] = parseInt(value, 10);
                            }

                            if (isNaN(result[key])) {
                                throw new Error(`parameters ${key} noneconvertfor: ${value}`);
                            }
                        } else {
                            result[key] = value;
                        }
                        break;

                    case 'boolean':
                        if (typeof value === 'string') {
                            const lowerValue = value.toLowerCase();
                            if (lowerValue === 'true' || lowerValue === '1' || lowerValue === 'yes') {
                                result[key] = true;
                            } else if (lowerValue === 'false' || lowerValue === '0' || lowerValue === 'no') {
                                result[key] = false;
                            } else {
                                throw new Error(`parameters ${key} noneconvertforvalue: ${value}`);
                            }
                        } else {
                            result[key] = value;
                        }
                        break;

                    case 'array':
                        if (typeof value === 'string') {
                            try {
                                result[key] = JSON.parse(value);
                                if (!Array.isArray(result[key])) {
                                    throw new Error('parseresultnotyesarray');
                                }
                            } catch (e) {
                                throw new Error(`parameters ${key} noneconvertforarray: ${value}`);
                            }
                        } else {
                            result[key] = value;
                        }
                        break;

                    case 'object':
                        if (typeof value === 'string') {
                            try {
                                result[key] = JSON.parse(value);
                                if (Array.isArray(result[key]) || typeof result[key] !== 'object') {
                                    throw new Error('parseresultnotyesobject');
                                }
                            } catch (e) {
                                throw new Error(`parameters ${key} noneconvertforobject: ${value}`);
                            }
                        } else {
                            result[key] = value;
                        }
                        break;

                    default:
                        result[key] = value;
                }
            } catch (error) {
                console.error(`parameterstypeconverterror: ${error.message}`);
                result[key] = value;
            }
        }

        return result;
    }

    /**
     * @param func originalfunction
     * @param params functionparameters
     * @param successMessage successmessage
     * @param failMessage failedmessage
     */
    async function writer_wrap<T>(
        func: (params: any) => Promise<any>,
        params: any,
        successMessage: string,
        failMessage: string
    ): Promise<void> {
        try {
            console.log(`startfunction: ${func.name || 'anonymousfunction'}`);
            console.log(`parameters:`, JSON.stringify(params, undefined, 2));

            const result = await func(params);

            console.log(`function ${func.name || 'anonymousfunction'} result:`, JSON.stringify(result, undefined, 2));

            if (result === undefined) return;

            // according toresulttypeprocess
            if (typeof result === "boolean") {
                complete({
                    success: result,
                    message: result ? successMessage : failMessage
                });
            } else {
                // datatyperesult
                complete({
                    success: true,
                    message: successMessage,
                    data: result
                });
            }
        } catch (error) {
            console.error(`function ${func.name || 'anonymousfunction'} failed!`);
            console.error(`errorinformation: ${error.message}`);
            console.error(`errorheapstack: ${error.stack}`);

            // processerror
            complete({
                success: false,
                message: `${failMessage}: ${error.message}`,
                error_stack: error.stack
            });
        }
    }

    /**
     * @param dir directorypath
     * @returns file pathlist
     */
    async function readFilesRecursively(dir: string, fileList: string[] = [], extensions?: string[]): Promise<string[]> {
        try {
            const listResult = await Tools.Files.list(dir);
            const entries = listResult.entries || [];

            for (const entry of entries) {
                const filePath = `${dir}/${entry.name}`;

                if (entry.isDirectory) {
                    await readFilesRecursively(filePath, fileList, extensions);
                } else {
                    if (!extensions || extensions.length === 0 ||
                        extensions.some(ext => entry.name.toLowerCase().endsWith(ext.toLowerCase()))) {
                        fileList.push(filePath);
                    }
                }
            }
        } catch (error) {
            console.error(`directoryfailed: ${error.message}`);
        }

        return fileList;
    }

    /**
     */
    async function search_code_in_folder(params: any): Promise<any> {
        const paramTypes = {
            recursive: 'boolean',
        };

        params = convertParamTypes(params, paramTypes);

        const {
            folder_path,
            pattern,
            file_extensions = '.js,.ts,.jsx,.tsx,.java,.cs,.py',
            recursive = true
        } = params;

        if (!folder_path) {
            throw new Error('filepathnotcanfornull');
        }
        if (!pattern) {
            throw new Error('modenotcanfornull');
        }

        try {
            const patternRegex = new RegExp(pattern, 'gm');
            const extensions = file_extensions.split(',');
            let files: string[];

            if (recursive) {
                files = await readFilesRecursively(folder_path, [], extensions);
            } else {
                const listResult = await Tools.Files.list(folder_path);
                const entries = listResult.entries || [];

                files = entries
                    .filter(entry =>
                        !entry.isDirectory &&
                        extensions.some(ext => entry.name.toLowerCase().endsWith(ext.toLowerCase()))
                    )
                    .map(entry => `${folder_path}/${entry.name}`);
            }

            const results: any[] = [];

            for (const file of files) {
                try {
                    const fileResult = await Tools.Files.read(file);
                    const content = fileResult.content || '';
                    const matches: any[] = [];
                    let match;

                    patternRegex.lastIndex = 0; // correct
                    while ((match = patternRegex.exec(content)) !== undefined) {
                        const lineNumber = content.substring(0, match.index).split('\n').length;
                        const lineContent = content.split('\n')[lineNumber - 1];

                        matches.push({
                            match: match[0],
                            line: lineNumber,
                            content: lineContent
                        });
                    }

                    if (matches.length > 0) {
                        results.push({
                            file: file,
                            matches: matches
                        });
                    }
                } catch (error) {
                    console.error(`processfile ${file} whenoutwrong: ${error.message}`);
                }
            }

            return results;
        } catch (error) {
            throw new Error(`codewhenoutwrong: ${error.message}`);
        }
    }

    /**
     */
    async function extract_functions(params: any): Promise<any> {
        const paramTypes = {
            recursive: 'boolean',
        };

        params = convertParamTypes(params, paramTypes);

        const {
            folder_path,
            function_name_pattern = '.*',
            file_extensions = '.js,.ts,.jsx,.tsx',
            recursive = true
        } = params;

        if (!folder_path) {
            throw new Error('filepathnotcanfornull');
        }

        try {
            const functionPatterns = [
                `function\\s+(${function_name_pattern})\\s*\\([^)]*\\)\\s*\\{`,
                `(?:const|let|var)\\s+(${function_name_pattern})\\s*=\\s*function\\s*\\([^)]*\\)\\s*\\{`,
                `(?:const|let|var)\\s+(${function_name_pattern})\\s*=\\s*\\([^)]*\\)\\s*=>\\s*\\{`,
                // classmethod: name() {}
                `(?:async\\s+)?(${function_name_pattern})\\s*\\([^)]*\\)\\s*\\{`
            ];

            const combinedPattern = functionPatterns.join('|');

            return await search_code_in_folder({
                folder_path,
                pattern: combinedPattern,
                file_extensions,
                recursive
            });

        } catch (error) {
            throw new Error(`functionwhenoutwrong: ${error.message}`);
        }
    }

    /**
     */
    async function extract_function_block(params: any): Promise<any> {
        const paramTypes = {
            include_line_numbers: 'boolean',
        };

        params = convertParamTypes(params, paramTypes);

        const {
            file_path,
            function_name,
            include_line_numbers = false
        } = params;

        if (!file_path) {
            throw new Error('file pathnotcanfornull');
        }
        if (!function_name) {
            throw new Error('functionnamenotcanfornull');
        }

        try {
            const fileResult = await Tools.Files.read(file_path);
            const content = fileResult.content || '';
            const lines = content.split('\n');

            const functionPatterns = [
                `function\\s+${function_name}\\s*\\([^)]*\\)\\s*\\{`,
                `(?:const|let|var)\\s+${function_name}\\s*=\\s*function\\s*\\([^)]*\\)\\s*\\{`,
                `(?:const|let|var)\\s+${function_name}\\s*=\\s*\\([^)]*\\)\\s*=>\\s*\\{`,
                // classmethod: name() {}
                `(?:async\\s+)?${function_name}\\s*\\([^)]*\\)\\s*\\{`
            ];

            const combinedPattern = functionPatterns.join('|');
            const functionRegex = new RegExp(combinedPattern);

            let startLine = -1;
            for (let i = 0; i < lines.length; i++) {
                if (functionRegex.test(lines[i])) {
                    startLine = i;
                    break;
                }
            }

            if (startLine === -1) {
                return { error: `nottofunction: ${function_name}` };
            }

            let bracesCount = 0;
            let endLine = startLine;

            const openingBraces = (lines[startLine].match(/{/g) || []).length;
            const closingBraces = (lines[startLine].match(/}/g) || []).length;
            bracesCount = openingBraces - closingBraces;

            for (let i = startLine + 1; i < lines.length; i++) {
                const openBraces = (lines[i].match(/{/g) || []).length;
                const closeBraces = (lines[i].match(/}/g) || []).length;

                bracesCount += openBraces;
                bracesCount -= closeBraces;

                if (bracesCount === 0) {
                    endLine = i;
                    break;
                }
            }

            const functionBlock = lines.slice(startLine, endLine + 1).join('\n');

            const result: any = {
                function_name,
                code: functionBlock,
            };

            if (include_line_numbers) {
                result.start_line = startLine + 1; // convertfor1-based
                result.end_line = endLine + 1;
            }

            return result;

        } catch (error) {
            throw new Error(`functioncodeblockwhenoutwrong: ${error.message}`);
        }
    }

    /**
     */
    async function find_code_blocks(params: any): Promise<any> {
        const paramTypes = {
            include_line_numbers: 'boolean',
        };

        params = convertParamTypes(params, paramTypes);

        const {
            file_path,
            block_pattern,
            include_line_numbers = false
        } = params;

        if (!file_path) {
            throw new Error('file pathnotcanfornull');
        }
        if (!block_pattern) {
            throw new Error('codeblockmodenotcanfornull');
        }

        try {
            const fileResult = await Tools.Files.read(file_path);
            const content = fileResult.content || '';
            const blockRegex = new RegExp(block_pattern, 'gm');

            const matches: any[] = [];
            let match;

            while ((match = blockRegex.exec(content)) !== undefined) {
                const matchText = match[0];
                const startIndex = match.index;

                const lines = content.substring(0, startIndex).split('\n');
                const startLine = lines.length;

                let endIndex = startIndex + matchText.length;
                let bracesCount = 0;

                if (matchText.includes('{')) {
                    const initialOpenBraces = (matchText.match(/{/g) || []).length;
                    const initialCloseBraces = (matchText.match(/}/g) || []).length;
                    bracesCount = initialOpenBraces - initialCloseBraces;

                    if (bracesCount > 0) {
                        const remainingContent = content.substring(endIndex);
                        let currentPos = 0;

                        for (let i = 0; i < remainingContent.length; i++) {
                            const char = remainingContent[i];

                            if (char === '{') {
                                bracesCount++;
                            } else if (char === '}') {
                                bracesCount--;

                                if (bracesCount === 0) {
                                    currentPos = i + 1; // +1 including
                                    break;
                                }
                            }
                        }

                        endIndex += currentPos;
                    }
                }

                const codeBlock = content.substring(startIndex, endIndex);

                const blockLines = codeBlock.split('\n');
                const endLine = startLine + blockLines.length - 1;

                const result: any = {
                    block: codeBlock,
                };

                if (include_line_numbers) {
                    result.start_line = startLine;
                    result.end_line = endLine;
                }

                matches.push(result);
            }

            return {
                file: file_path,
                blocks: matches
            };

        } catch (error) {
            throw new Error(`codeblockwhenoutwrong: ${error.message}`);
        }
    }

    /**
     */
    async function read_regex_matches(params: any): Promise<any> {
        const paramTypes = {
            include_line_numbers: 'boolean',
        };

        params = convertParamTypes(params, paramTypes);

        const {
            file_path,
            regex,
            include_line_numbers = false
        } = params;

        if (!file_path) {
            throw new Error('file pathnotcanfornull');
        }
        if (!regex) {
            throw new Error('correctnotcanfornull');
        }

        try {
            const fileResult = await Tools.Files.read(file_path);
            const content = fileResult.content || '';
            const lines = content.split('\n');
            const pattern = new RegExp(regex, 'gm');

            const matches: any[] = [];
            let match;

            while ((match = pattern.exec(content)) !== undefined) {
                const lineNumber = content.substring(0, match.index).split('\n').length;
                const lineContent = content.split('\n')[lineNumber - 1];

                const result: any = {
                    match: match[0],
                    content: lineContent,
                };

                if (include_line_numbers) {
                    result.line = lineNumber;
                }

                if (match.length > 1) {
                    result.groups = match.slice(1);
                }

                matches.push(result);
            }

            return {
                file: file_path,
                matches: matches
            };

        } catch (error) {
            throw new Error(`correctwhenoutwrong: ${error.message}`);
        }
    }

    return {
        search_code_in_folder: (params: any) => writer_wrap(search_code_in_folder, params, 'codedone', 'codefailed'),
        extract_functions: (params: any) => writer_wrap(extract_functions, params, 'functiondone', 'functionfailed'),
        extract_function_block: (params: any) => writer_wrap(extract_function_block, params, 'functioncodeblockdone', 'functioncodeblockfailed'),
        find_code_blocks: (params: any) => writer_wrap(find_code_blocks, params, 'codeblockdone', 'codeblockfailed'),
        read_regex_matches: (params: any) => writer_wrap(read_regex_matches, params, 'correctdone', 'correctfailed')
    };
})();

exports.search_code_in_folder = writer.search_code_in_folder;
exports.extract_functions = writer.extract_functions;
exports.extract_function_block = writer.extract_function_block;
exports.find_code_blocks = writer.find_code_blocks;
exports.read_regex_matches = writer.read_regex_matches;
